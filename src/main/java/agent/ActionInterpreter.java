package agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import engine.commands.ActionProposal;
import engine.commands.ActionType;
import engine.core.GameState;
import engine.world.Direction;
import engine.world.Exit;
import engine.world.Location;
import engine.world.NPC;
import engine.world.Region;
import llm.LLMClient;
import llm.LlmRequest;
import llm.LlmResponse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Turns the player's free text into action proposals with the language model (F02), e.g.
 * "pick up the iron key and go north" into TAKE "iron key" and MOVE "north".
 *
 * <p>Pattern role: <b>ConcreteClass</b> of the Template Method pattern. The model must answer
 * {@code {"actions":[{"type":..,"target":..,"secondTarget":..}]}}; {@link #parse} also accepts
 * common variations of that shape and rejects malformed JSON and unknown action types;
 * {@link #isValid} rejects answers the command factory could not build (a missing target) or that
 * are implausible (too many actions, very long targets), so such output never reaches
 * {@code CommandFactory}. The prompt also holds the story memory, focused on the current location;
 * it is context only, never parsed into actions. The fallback is {@link OfflineFallbackParser}. Whether
 * a valid proposal may actually happen is still decided by the rules engine: the model is asked to
 * translate what the player wants even when it looks impossible, so the engine can say why it is not
 * (F02, UC02 4a), and a leading "the", "a" or "an" is dropped from every target, as the keyword parser does.
 *
 * <p>Keyword safety net (an addition to SD02): when the model answers with no action at all,
 * {@link #interpret} also tries the keyword parser on the text. If that finds actions (say "east" at a
 * locked door, which a model may wrongly think it should refuse), they are used, so a simple command
 * still reaches the rules engine and its real reason; otherwise the text was not understood. This uses no
 * model output, so the reason the player sees never depends on the model.
 *
 * <p>Grounding check (an addition to SD02, after KUMA Case 07): the model may not add an action the player's
 * line does not ask for. Each action must be <i>grounded</i> in the line: the line holds a typical verb for its
 * type ({@link #VERBS}), or mentions its target (any word of three or more characters of the target, compared
 * in lower case without punctuation or a possessive "'s"; for MOVE also the other half of an exit's
 * direction/place pair and n, s, e, w; for TALK also the person's role). LOOK and INVENTORY change nothing and
 * need no grounding; the second target (PUT's container) is not checked. If any action is not grounded, the
 * whole answer counts as empty, all or nothing like the keyword parser: the keyword safety net then reads the
 * line itself, and if it finds nothing the text was not understood. There is no retry and no basic-mode
 * notice, because the model did answer; LLM_DEBUG names the action that was dropped.
 */
public class ActionInterpreter extends LlmTask<String, List<ActionProposal>> {

    private static final int MAX_TOKENS = 300;
    private static final int MAX_ACTIONS = 5;
    private static final int MAX_TARGET_LENGTH = 60;
    static final Set<String> TYPE_FIELDS = Set.of("type", "action", "actiontype");
    private static final Set<String> TARGET_FIELDS = Set.of("target", "object");
    private static final Set<String> SECOND_TARGET_FIELDS = Set.of("secondtarget", "container");
    private static final Set<ActionType> NEED_TARGET = EnumSet.of(ActionType.MOVE, ActionType.TAKE,
            ActionType.DROP, ActionType.PUT, ActionType.USE, ActionType.EQUIP, ActionType.TALK, ActionType.ATTACK);

    private static final Pattern LEADING_ARTICLE = Pattern.compile("^(?i:the|a|an)\\s+");

    /** Typical verbs per action type: one of them in the line grounds an action of that type (see the class comment). */
    static final Map<ActionType, Set<String>> VERBS = Map.of(
            ActionType.MOVE, Set.of("go", "head", "walk", "run", "travel", "return", "back", "leave", "enter",
                    "move", "exit"),
            ActionType.ATTACK, Set.of("attack", "fight", "kill", "hit", "strike", "slash", "stab"),
            ActionType.TALK, Set.of("talk", "chat", "speak", "ask", "greet"),
            ActionType.TAKE, Set.of("take", "grab", "pick", "get"),
            ActionType.DROP, Set.of("drop", "leave", "put", "pack", "place", "store"),
            ActionType.PUT, Set.of("drop", "leave", "put", "pack", "place", "store"),
            ActionType.USE, Set.of("use", "drink", "eat", "heal", "consume"),
            ActionType.EQUIP, Set.of("equip", "wield", "draw", "hold", "wear"),
            ActionType.FLEE, Set.of("flee", "escape", "retreat", "run"),
            ActionType.LEAVE, Set.of("leave", "bye", "goodbye"));
    /** Read-only actions: allowed without grounding. */
    private static final Set<ActionType> NEED_NO_GROUNDING = EnumSet.of(ActionType.LOOK, ActionType.INVENTORY);
    private static final int MIN_NAME_WORD_LENGTH = 3;
    private static final Set<String> NOT_NAME_WORDS = Set.of("the", "and");
    private static final Map<String, String> DIRECTION_LETTERS = Map.of(
            "n", "north", "s", "south", "e", "east", "w", "west");
    private static final Pattern POSSESSIVE = Pattern.compile("['\u2019]s\\b");
    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private final OfflineFallbackParser offlineParser = new OfflineFallbackParser();

    public ActionInterpreter(LLMClient llm, PromptBuilder prompts, ResponseParser parser, GameState state) {
        super(llm, prompts, parser, state);
    }

    /**
     * The actions in the text; empty if it was not understood. An answer from the model with an action the
     * text does not ask for counts as empty; an empty answer is checked with the keyword parser (see the class
     * comment).
     */
    public List<ActionProposal> interpret(String text) {
        List<ActionProposal> proposals = run(text);
        if (isFallbackUsed()) {
            return proposals;
        }
        if (!proposals.isEmpty()) {
            List<ActionProposal> ungrounded = ungrounded(proposals, text);
            if (ungrounded.isEmpty()) {
                return proposals;
            }
            debugLine("the model's actions are not in the player's line: " + ungrounded.stream()
                    .map(ActionInterpreter::describe).collect(Collectors.joining(", ")) + "; none of its actions used");
        }
        List<ActionProposal> keywords = offlineParser.parse(text);
        if (!keywords.isEmpty()) {
            debugLine("the model proposed no action; the keyword parser found " + keywords.size());
        }
        return keywords;
    }

    @Override
    protected LlmRequest buildPrompt(String input) {
        String system = prompts.fromTemplate("interpret.system", Map.of());
        String user = prompts.fromTemplate("interpret.user", Map.of(
                "state", prompts.stateSummary(state),
                "memory", prompts.memoryContext(state.currentLocation().getId(), PromptBuilder.MAX_MEMORY_CHARS),
                "input", input));
        return new LlmRequest(system, user, true, MAX_TOKENS);
    }

    /**
     * {@code null} if the reply holds no usable JSON or names an action type the game does not
     * have. Accepted shapes: {@code {"actions":[...]}}, a bare array of actions, or a single action
     * object. Field names are matched ignoring case and underscores ({@code type}/{@code action},
     * {@code target}/{@code object}, {@code secondTarget}/{@code container}); action types ignore case.
     */
    @Override
    protected List<ActionProposal> parse(LlmResponse response) {
        JsonArray actions = actions(parser.parseJson(response.getText(), JsonElement.class));
        if (actions == null) {
            return null;
        }
        List<ActionProposal> proposals = new ArrayList<>();
        for (JsonElement element : actions) {
            ActionProposal proposal = element.isJsonObject() ? proposal(element.getAsJsonObject()) : null;
            if (proposal == null) {
                return null;
            }
            proposals.add(proposal);
        }
        return List.copyOf(proposals);
    }

    /**
     * One action object as a proposal, with the same field aliases as {@link #parse}; {@code null} if
     * its type is missing or not an action type of the game. Also used for an NPC reply's side effect.
     */
    static ActionProposal proposal(JsonObject action) {
        ActionType type = actionType(field(action, TYPE_FIELDS));
        if (type == null) {
            return null;
        }
        return new ActionProposal(type, clean(field(action, TARGET_FIELDS)), clean(field(action, SECOND_TARGET_FIELDS)));
    }

    /**
     * Valid if there are at most {@code MAX_ACTIONS} actions, every action that needs a target has
     * one (PUT also a container), and no target is longer than {@code MAX_TARGET_LENGTH}. An empty
     * list is valid: the model understood that there is nothing to do.
     */
    @Override
    protected boolean isValid(List<ActionProposal> output, String input) {
        return problem(output) == null;
    }

    @Override
    protected String describeInvalid(List<ActionProposal> output, String input) {
        String problem = problem(output);
        return problem == null ? super.describeInvalid(output, input) : problem;
    }

    /** The first rule the proposals break, or {@code null} if they break none. */
    private static String problem(List<ActionProposal> output) {
        if (output.size() > MAX_ACTIONS) {
            return "too many actions (" + output.size() + ", at most " + MAX_ACTIONS + ")";
        }
        for (ActionProposal proposal : output) {
            String type = proposal.getType().name().toLowerCase(Locale.ROOT);
            if (NEED_TARGET.contains(proposal.getType()) && proposal.getTarget() == null) {
                return type + " needs a target";
            }
            if (proposal.getType() == ActionType.PUT && proposal.getSecondTarget() == null) {
                return "put needs a container (secondTarget)";
            }
            if (tooLong(proposal.getTarget()) || tooLong(proposal.getSecondTarget())) {
                return type + " has a target longer than " + MAX_TARGET_LENGTH + " characters";
            }
        }
        return null;
    }

    @Override
    protected List<ActionProposal> fallback(String input) {
        return offlineParser.parse(input);
    }

    /** The proposals the line does not ask for, in order; empty if every one is grounded. */
    private List<ActionProposal> ungrounded(List<ActionProposal> proposals, String line) {
        Set<String> words = words(line);
        return proposals.stream().filter(proposal -> !isGrounded(proposal, words)).toList();
    }

    private boolean isGrounded(ActionProposal proposal, Set<String> line) {
        ActionType type = proposal.getType();
        if (NEED_NO_GROUNDING.contains(type)
                || !Collections.disjoint(VERBS.getOrDefault(type, Set.of()), line)) {
            return true;
        }
        String target = proposal.getTarget();
        if (target == null) {
            return false;
        }
        return switch (type) {
            case MOVE -> moveIsGrounded(target, withDirectionNames(line));
            case TALK -> mentions(line, target) || mentionsPerson(line, target);
            default -> mentions(line, target);
        };
    }

    /**
     * The line names the target, or the other half of an exit of the current location: the place for a
     * direction target, the direction for a place target.
     */
    private boolean moveIsGrounded(String target, Set<String> line) {
        Location here = state.currentLocation();
        Direction direction = direction(target);
        if (direction != null) {
            Exit exit = here.getExit(direction);
            return line.contains(directionName(direction))
                    || exit != null && mentions(line, exit.getDestination().getName());
        }
        Exit exit = here.findExitTo(target);
        return mentions(line, target) || exit != null && line.contains(directionName(exit.getDirection()));
    }

    /** The line names, by name or role, the person the target means (wherever that person is). */
    private boolean mentionsPerson(Set<String> line, String target) {
        for (Region region : state.getWorld().getRegions()) {
            for (Location location : region.getLocations()) {
                for (NPC npc : location.getNpcs()) {
                    if (npc.isCalled(target) && (mentions(line, npc.getName()) || mentions(line, npc.getRole()))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Whether the line holds a word of the name that is at least three characters long ("the", "and" do not count). */
    private static boolean mentions(Set<String> line, String name) {
        return words(name).stream()
                .anyMatch(word -> word.length() >= MIN_NAME_WORD_LENGTH && !NOT_NAME_WORDS.contains(word)
                        && line.contains(word));
    }

    /** The words of the text in lower case, without punctuation and without a possessive "'s". */
    static Set<String> words(String text) {
        String plain = POSSESSIVE.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
        return Arrays.stream(NOT_A_WORD.split(plain)).filter(word -> !word.isEmpty())
                .collect(Collectors.toCollection(HashSet::new));
    }

    /** The words plus the direction each of n, s, e, w among them stands for. */
    private static Set<String> withDirectionNames(Set<String> words) {
        Set<String> result = new HashSet<>(words);
        DIRECTION_LETTERS.forEach((letter, name) -> {
            if (words.contains(letter)) {
                result.add(name);
            }
        });
        return result;
    }

    /** The direction a target means ("north" or "n", any case), or {@code null} if it is no direction. */
    private static Direction direction(String target) {
        String name = target.trim().toLowerCase(Locale.ROOT);
        name = DIRECTION_LETTERS.getOrDefault(name, name);
        for (Direction direction : Direction.values()) {
            if (directionName(direction).equals(name)) {
                return direction;
            }
        }
        return null;
    }

    private static String directionName(Direction direction) {
        return direction.name().toLowerCase(Locale.ROOT);
    }

    /** "move north", "flee": for the debug output. */
    private static String describe(ActionProposal proposal) {
        String type = proposal.getType().name().toLowerCase(Locale.ROOT);
        return proposal.getTarget() == null ? type : type + " " + proposal.getTarget();
    }

    private static ActionType actionType(String name) {
        if (name == null) {
            return null;
        }
        try {
            return ActionType.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknownType) {
            return null;
        }
    }

    /** The target trimmed and without a leading article; {@code null} if nothing is left. */
    private static String clean(String target) {
        if (target == null) {
            return null;
        }
        String cleaned = LEADING_ARTICLE.matcher(target.trim()).replaceFirst("").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static boolean tooLong(String target) {
        return target != null && target.length() > MAX_TARGET_LENGTH;
    }

    /** The action list of the reply: its "actions" array, the reply itself if it is an array, or a single action. */
    private static JsonArray actions(JsonElement root) {
        if (root == null) {
            return null;
        }
        if (root.isJsonArray()) {
            return root.getAsJsonArray();
        }
        if (!root.isJsonObject()) {
            return null;
        }
        JsonObject object = root.getAsJsonObject();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (normalize(entry.getKey()).equals("actions")) {
                return entry.getValue().isJsonArray() ? entry.getValue().getAsJsonArray() : null;
            }
        }
        if (field(object, TYPE_FIELDS) != null) {
            JsonArray single = new JsonArray();
            single.add(object);
            return single;
        }
        return null;
    }

    /** The text of the first field whose normalized name is one of {@code names}; {@code null} if absent, null or not text. */
    static String field(JsonObject object, Set<String> names) {
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (names.contains(normalize(entry.getKey()))) {
                JsonElement value = entry.getValue();
                return value.isJsonPrimitive() ? value.getAsString() : null;
            }
        }
        return null;
    }

    /** A field name in lower case without underscores and dashes, so "second_target" matches "secondTarget". */
    static String normalize(String fieldName) {
        return fieldName.replace("_", "").replace("-", "").trim().toLowerCase(Locale.ROOT);
    }
}
