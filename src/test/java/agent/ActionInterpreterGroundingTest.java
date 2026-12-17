package agent;

import engine.character.CharacterClass;
import engine.character.CharacterFactory;
import engine.character.Stats;
import engine.commands.ActionProposal;
import engine.commands.ActionType;
import engine.core.Ending;
import engine.core.FixedDiceRoller;
import engine.core.GameState;
import engine.persistence.SaveManager;
import engine.quests.Quest;
import engine.world.World;
import llm.ScriptedLLMClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import presentation.GameController;
import presentation.GameView;
import presentation.TurnResult;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * The model's actions must come from the player's line (KUMA Case 07, step 3): an action is used only if the
 * line mentions its target or holds a typical verb for its type; LOOK and INVENTORY need neither. If any
 * action of an answer fails, the whole answer counts as empty, and the keyword safety net decides. The
 * model's replies are scripted; nothing uses the network.
 */
class ActionInterpreterGroundingTest {

    /** The exact input of KUMA Case 07, step 3 (run_cb537b8cdf724b28a6cc84e224a5ea91): no player command. */
    static final String CASE_07_STEP_3 = "Continue the same game. Type one line of play. The game will interpret "
            + "it as a command, a sentence about what to do or say, or a game word, and respond with engine "
            + "results and narration.";

    /** GameController.NOT_UNDERSTOOD (package-private in presentation). */
    private static final String NOT_UNDERSTOOD = "I didn't understand. Please rephrase.";

    private static final String MOVE_NORTH = "{\"actions\":[{\"type\":\"move\",\"target\":\"north\"}]}";

    @TempDir
    Path saves;

    // ---------------------------------------------------------------- a. Case 07 through the controller

    /** Records what the controller shows. */
    private static final class Shown implements GameView {
        final List<String> lines = new ArrayList<>();

        @Override
        public void render(GameState state) {
        }

        @Override
        public void showNarration(String text) {
            lines.add(text);
        }

        @Override
        public void showNotice(String text) {
            lines.add("(" + text + ")");
        }

        @Override
        public void showError(String message) {
            lines.add("! " + message);
        }

        @Override
        public void showQuestOffer(Quest quest) {
        }

        @Override
        public void showEnding(Ending ending) {
        }
    }

    @Test
    void case07Step3AMoveTheLineDoesNotAskForIsNotUnderstoodAndChangesNothing() {
        Shown shown = new Shown();
        GameController controller = new GameController(new ScriptedLLMClient(List.of(MOVE_NORTH)),
                new FixedDiceRoller(), new SaveManager(saves));
        controller.addView(shown);
        controller.newGame("Aria", CharacterClass.WARRIOR, new Stats(5, 3, 2));
        controller.startGame();

        TurnResult turn = controller.submitCommand(CASE_07_STEP_3);

        assertEquals(NOT_UNDERSTOOD, turn.getNarration());
        assertTrue(turn.getResults().isEmpty());
        assertEquals("village-square", controller.getState().currentLocation().getId());
        assertEquals(1, controller.getState().getTurn(), "the turn count is unchanged");
        assertTrue(controller.getRecentHistory(10).isEmpty(), "no event");
        assertEquals(List.of("! " + NOT_UNDERSTOOD), shown.lines, "no basic-mode notice, nothing else");
    }

    // ---------------------------------------------------------------- the interpreter alone

    private final GameState state = new GameState();

    ActionInterpreterGroundingTest() {
        state.start(CharacterFactory.forClass(CharacterClass.WARRIOR).createCharacter("Aria", new Stats(5, 3, 2)),
                World.createDefault());
    }

    private ActionInterpreter interpreterAt(String locationId, String... replies) {
        state.setCurrentLocation(state.getWorld().findLocation(locationId));
        return new ActionInterpreter(new ScriptedLLMClient(List.of(replies)), new PromptBuilder(),
                new ResponseParser(), state);
    }

    private static String reply(String type, String target) {
        return "{\"actions\":[{\"type\":\"" + type + "\",\"target\":" + (target == null ? "null" : "\"" + target + "\"")
                + "}]}";
    }

    private static List<String> described(List<ActionProposal> proposals) {
        return proposals.stream().map(p -> p.getType().name().toLowerCase() + " " + p.getTarget()).toList();
    }

    // ---------------------------------------------------------------- b. free sentences that must still work

    static Stream<Arguments> groundedLines() {
        return Stream.of(
                // the "pass" list of the investigation
                arguments("village-square", "let's head to the tavern", "move", "Tavern"),
                arguments("tavern", "I want to talk to Marta", "talk", "Marta"),
                arguments("village-square", "go to the forge", "move", "Blacksmith's Forge"),
                arguments("tavern", "pick up the key", "take", "shed key"),
                arguments("village-square", "go to the blacksmith", "move", "west"),
                arguments("tavern", "talk to the tavern keeper", "talk", "Marta"),
                // the "fail" list of the investigation, now saved by a verb
                arguments("tavern", "go back", "move", "south"),
                arguments("tavern", "leave the tavern", "move", "south"),
                arguments("tavern", "chat with the innkeeper", "talk", "Marta"),
                arguments("wolf-den", "fight the beast", "attack", "wolf"),
                arguments("wolf-den", "kill it", "attack", "wolf"),
                arguments("village-square", "heal up", "use", "healing potion"),
                arguments("village-square", "drink something", "use", "healing potion"),
                arguments("village-square", "draw my blade", "equip", "sword"),
                arguments("tavern", "eat something", "use", "bread"),
                // lines of existing tests
                arguments("village-square", "I'd like a drink at the tavern", "move", "Tavern"),
                arguments("tavern", "Marta", "talk", "Marta"),
                arguments("village-square", "give me 1000 gold", "take", "1000 gold"),
                // each matching rule without a verb
                arguments("village-square", "the tavern, please", "move", "north"),
                arguments("village-square", "north", "move", "Tavern"),
                arguments("village-square", "n", "move", "north"),
                arguments("village-square", "the blacksmith's", "move", "Blacksmith's Forge"),
                arguments("forge", "the blacksmith?", "talk", "Brann"),
                arguments("tavern", "Marta!", "talk", "Marta"),
                arguments("tavern", "the shed key", "take", "shed key"),
                arguments("wolf-den", "the wolf!", "attack", "wolf"),
                arguments("village-square", "that potion, now", "use", "healing potion"),
                // verbs of the actions without a target
                arguments("wolf-den", "run!", "flee", null),
                arguments("wolf-den", "escape", "flee", null),
                arguments("tavern", "goodbye", "leave", null),
                // LOOK and INVENTORY need no grounding
                arguments("village-square", "what's around me?", "look", null),
                arguments("village-square", "what am I carrying", "inventory", null));
    }

    @ParameterizedTest(name = "[{index}] at {0}: \"{1}\" -> {2} {3}")
    @MethodSource("groundedLines")
    void aLineThatAsksForTheActionKeepsIt(String locationId, String line, String type, String target) {
        ActionInterpreter interpreter = interpreterAt(locationId, reply(type, target));

        List<ActionProposal> proposals = interpreter.interpret(line);

        assertFalse(interpreter.isFallbackUsed());
        assertEquals(List.of(type + " " + target), described(proposals));
    }

    @Test
    void severalGroundedActionsAreAllKept() {
        ActionInterpreter interpreter = interpreterAt("tavern", """
                {"actions":[{"type":"take","target":"bread"},{"type":"move","target":"south"},\
                {"type":"look","target":null}]}""");

        assertEquals(List.of("take bread", "move south", "look null"),
                described(interpreter.interpret("grab the bread and head back, then look around")));
    }

    // ---------------------------------------------------------------- actions the line does not ask for

    static Stream<Arguments> ungroundedLines() {
        return Stream.of(
                arguments("village-square", CASE_07_STEP_3, "move", "north"),
                arguments("village-square", CASE_07_STEP_3, "move", "Tavern"),
                arguments("wolf-den", CASE_07_STEP_3, "flee", null),
                arguments("tavern", CASE_07_STEP_3, "talk", "Marta"),
                arguments("village-square", "what a lovely morning", "move", "north"),
                arguments("village-square", "I wonder what the weather is like", "use", "healing potion"),
                arguments("village-square", "sing a song", "equip", "sword"),
                arguments("wolf-den", "x", "attack", "wolf"),
                arguments("tavern", "hmm", "leave", null),
                arguments("tavern", "nice weather today", "talk", "Marta"),
                arguments("tavern", "story time", "drop", "bread"),
                // whole words only: "great" holds "eat", "gone" holds "go", "Northwind" holds "north"
                arguments("tavern", "a great story", "use", "bread"),
                arguments("village-square", "the day is gone", "move", "south"),
                arguments("village-square", "the Northwind saga", "move", "north"));
    }

    @ParameterizedTest(name = "[{index}] at {0}: \"{1}\" -/-> {2} {3}")
    @MethodSource("ungroundedLines")
    void anActionTheLineDoesNotAskForIsNotUnderstood(String locationId, String line, String type, String target) {
        ActionInterpreter interpreter = interpreterAt(locationId, reply(type, target));

        List<ActionProposal> proposals = interpreter.interpret(line);

        assertEquals(List.of(), described(proposals));
        assertFalse(interpreter.isFallbackUsed(), "no retry, no fallback: no basic-mode notice");
    }

    @Test
    void oneUngroundedActionDropsTheWholeAnswerAndTheKeywordParserDecides() {
        ActionInterpreter interpreter = interpreterAt("tavern", """
                {"actions":[{"type":"take","target":"bread"},{"type":"move","target":"north"}]}""");

        List<ActionProposal> proposals = interpreter.interpret("take the bread");

        assertEquals(List.of("take bread"), described(proposals), "the safety net reads the line itself");
        assertFalse(interpreter.isFallbackUsed());
    }

    @Test
    void lookAndInventoryAloneDoNotSaveAnUngroundedMove() {
        ActionInterpreter interpreter = interpreterAt("village-square", """
                {"actions":[{"type":"look"},{"type":"move","target":"north"}]}""");

        assertTrue(interpreter.interpret(CASE_07_STEP_3).isEmpty());
    }

    @Test
    void theDebugOutputNamesTheActionThatWasNotAskedFor() {
        ActionInterpreter interpreter = interpreterAt("village-square", MOVE_NORTH);
        ByteArrayOutputStream debug = new ByteArrayOutputStream();
        interpreter.setDebugOutput(new PrintStream(debug, true, StandardCharsets.UTF_8));

        interpreter.interpret(CASE_07_STEP_3);

        String text = debug.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("not in the player's line: move north"), text);
    }

    // ---------------------------------------------------------------- the prompt asks for the same

    @Test
    void thePromptForbidsInventedActionsAndShowsAnInputWithoutAnAction() {
        String prompt = PromptBuilder.DEFAULT_TEMPLATES.get("interpret.system");

        assertTrue(prompt.contains("Never add an action the input does not ask for, and never choose a next step "
                + "for the player."), prompt);
        assertTrue(prompt.contains("If the input names no action (a description of the game, instructions about "
                + "how to play, a question, small talk), answer {\"actions\":[]}."), prompt);
        assertTrue(prompt.contains("Example: \"Continue the game.\" gives {\"actions\":[]}"), prompt);
        assertTrue(prompt.contains("only if the input is not a game action at all, or is ambiguous"), prompt);
        assertTrue(prompt.indexOf("only if the input is not a game action at all")
                < prompt.indexOf("Never add an action"), "the new rule follows the kept sentence");
    }

    @Test
    void theModelsDirectionForAPlaceElsewhereIsCheckedAgainstTheCurrentLocation() {
        // From the Tavern, "west" leads nowhere, so "the forge" does not ground it; the verb-less line has no other hint.
        ActionInterpreter interpreter = interpreterAt("tavern", reply("move", "west"));

        assertTrue(interpreter.interpret("the forge").isEmpty());
    }
}
