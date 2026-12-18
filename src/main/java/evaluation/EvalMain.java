package evaluation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import engine.character.CharacterClass;
import engine.character.Stats;
import engine.core.DiceRoller;
import engine.persistence.SaveManager;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;
import llm.LLMClient;
import llm.OpenAiCompatibleClient;
import presentation.CliGameView;
import presentation.EnvConfig;
import presentation.GameApp;
import presentation.GameController;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/**
 * The KUMA evaluation entry point: {@code java -jar ai-game-master.jar --eval-session} (Stage 3). KUMA's
 * Python runner starts one Java process per Case, sends one JSON line per input and waits for one JSON line
 * back with the same id; it closes standard input at the end of the Case.
 *
 * <p><b>Protocol.</b> Each input line is {@code {"id": "...", "input": "...", "otlp": {...}}}; each answer is
 * {@code {"id": "...", "output": "...", "telemetry_export_ok": true|false}} on standard output, flushed at
 * once. Standard output carries nothing else (while the session runs, {@code System.out} is pointed at standard
 * error); every diagnostic goes to standard error. The session ends with exit code 0 at the end of the input,
 * and with exit code 1 after a line that is not such a request, a failure of the game, or a missing API key.
 *
 * <p><b>Session state.</b> One game for the whole Case: the controller, the world, the player, the quest
 * log, the event log, the story memory and the conversation state are created once, before the first input,
 * and every input is played in that same game. The game starts as the CLI starts it, without a model call:
 * the character is {@value #PLAYER_NAME}, a warrior with strength 5, agility 3 and intelligence 2 (the CLI's
 * preset), standing in the Village Square with the main quest "Recover the village relic" active; there is no
 * backstory. Saves go to {@code saves/} in the working directory; the evaluation image ships none.
 *
 * <p><b>One input.</b> The input is played exactly like a line typed in the terminal game
 * ({@link CliGameView#handleLine}): a natural-language command (the model proposes actions, the rules engine
 * decides), something said to the NPC in a conversation, or a CLI word (look, inventory, map, quests, journal,
 * history, help, accept, decline, flee, leave, save, load, saves). The answer is everything the game printed
 * for it: the engine's results, the narration, NPC speech, quest offers and notices (including the notices
 * that name a fallback to pre-written text), errors and an ending. Differences from the terminal game, so every
 * input gets exactly one answer: {@code quit} and {@code exit} answer {@link CliGameView#EVAL_QUIT} and the
 * session stays open; saving over an existing save answers "Not saved: ..." without asking; {@code new} answers
 * {@link CliGameView#EVAL_NO_NEW}; an empty input answers {@link CliGameView#EVAL_EMPTY}; {@code load} of a
 * missing save gives the game's normal error.
 *
 * <p><b>Model.</b> {@code LLM_PROVIDER} (deepseek, groq or offline; default deepseek) and the provider's key
 * ({@code DEEPSEEK_API_KEY} or {@code GROQ_API_KEY}, or {@code LLM_API_KEY}) come from the environment only:
 * the session never reads {@code .env}, and {@code LLM_DEBUG} is ignored. Offline play (no model) needs
 * {@value #ALLOW_OFFLINE}=1, which is for local tests only: without it, the session exits with code 1 both when
 * the provider's key is missing and when {@code LLM_PROVIDER=offline} (or {@code --llm offline}) is chosen; with
 * it, either case plays offline. Every input has a model time budget of
 * {@link #LLM_BUDGET} (90 seconds; the runner waits 120): when it runs out, the call in progress is cut off,
 * the model counts as unavailable for the rest of that input, every model task falls back to the game's
 * deterministic code, and the answer ends with {@link #budgetNotice}.
 *
 * <p><b>Trace.</b> Each input's spans are exported to that input's OTLP settings and checked before the answer
 * ({@link EvalTrace}): one {@code invoke_agent} span for the input, one {@code chat} span per model call
 * ({@link TracingLlmClient}) and one {@code execute_tool} span per command the rules engine processes
 * ({@link TracingCommandObserver}). {@code telemetry_export_ok} is true only when every export was confirmed.
 * With {@value #TRACE_DIAGNOSTICS}=1 (local diagnostics only), the {@code invoke_agent} span also gets
 * {@code narration.rejected_reason}: the exact rule of every narration the Narrator rejected in that input,
 * e.g. {@code HIT_MISS: it says "strike" but no attack hit}, while the answer keeps the notice "(The narration
 * is pre-written. Reason: invalid output.)". KUMA 0.3.10 keeps only allowlisted span attributes and marks a
 * trace with any other one partial, so the switch is off by default and must stay off in official runs.
 */
public final class EvalMain {

    /** The name of the evaluation character. */
    public static final String PLAYER_NAME = "Aria";
    /** The class of the evaluation character. */
    public static final CharacterClass PLAYER_CLASS = CharacterClass.WARRIOR;
    /** Strength 5, agility 3, intelligence 2: the CLI's warrior preset. */
    public static final Stats PLAYER_STATS = new Stats(5, 3, 2);
    /** The model time budget of one input. */
    public static final Duration LLM_BUDGET = Duration.ofSeconds(90);
    /** Set to 1 to allow offline play: the offline provider, or a missing key (local tests only). */
    public static final String ALLOW_OFFLINE = "EVAL_ALLOW_OFFLINE";
    /**
     * Set to 1 to record the Narrator's exact rejection reasons on each input's span
     * ({@code narration.rejected_reason}; local diagnostics only, KUMA drops the attribute).
     */
    public static final String TRACE_DIAGNOSTICS = "EVAL_TRACE_DIAGNOSTICS";

    static final int EXIT_OK = 0;
    static final int EXIT_FAILURE = 1;
    static final String ROOT_SPAN = "invoke_agent ai-game-master";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private EvalMain() {
    }

    /**
     * Starts the session with the provider from the command line ({@code null} for {@code LLM_PROVIDER}), the
     * dice seed ({@code null} for a random one) and the environment-only configuration.
     *
     * @return the exit code
     */
    public static int run(String providerOption, Long seed, EnvConfig config, InputStream in, PrintStream out,
                          PrintStream err) {
        String provider = GameApp.provider(providerOption, config).trim().toLowerCase(Locale.ROOT);
        if (!GameApp.isKnownProvider(provider)) {
            err.println("Evaluation: unknown LLM provider \"" + provider + "\" (use deepseek, groq or offline).");
            return EXIT_FAILURE;
        }
        boolean offlineAllowed = "1".equals(config.get(ALLOW_OFFLINE).orElse(""));
        if (provider.equals("offline")) {
            if (!offlineAllowed) {
                err.println("Evaluation: the offline provider plays without a model, which is for local tests only."
                        + " Set " + ALLOW_OFFLINE + "=1 to allow it, or use deepseek with DEEPSEEK_API_KEY.");
                return EXIT_FAILURE;
            }
            err.println("Evaluation: " + ALLOW_OFFLINE + "=1 is set, so the game plays offline (local tests only).");
        } else if (!GameApp.hasApiKey(provider, config)) {
            String setting = GameApp.apiKeySetting(provider);
            if (!offlineAllowed) {
                err.println("Evaluation: no API key for " + provider + ". Set " + setting + " in the environment"
                        + " (the evaluation session does not read .env), or set " + ALLOW_OFFLINE
                        + "=1 to play offline in a local test.");
                return EXIT_FAILURE;
            }
            err.println("Evaluation: no API key for " + provider + "; " + ALLOW_OFFLINE
                    + "=1 is set, so the game plays offline (local tests only).");
            provider = "offline";
        }
        boolean diagnostics = traceDiagnostics(config);
        if (diagnostics) {
            err.println("Evaluation: " + TRACE_DIAGNOSTICS + "=1 is set, so each input's span records the"
                    + " Narrator's rejection reasons (narration.rejected_reason). KUMA does not keep that attribute"
                    + " and marks the trace partial: local diagnostics only.");
        }
        LLMClient client = GameApp.createLlmClient(provider, config, err);
        DiceRoller dice = new DiceRoller(seed != null ? seed : System.nanoTime());
        return runSession(client, dice, new SaveManager(), LLM_BUDGET, in, out, err, EvalMain::traceFor, diagnostics);
    }

    /**
     * Runs the session with the given model client, dice, saves and model time budget: reads requests from
     * {@code in} until its end and answers each on {@code out} (see the class comment).
     *
     * @return the exit code
     */
    public static int runSession(LLMClient client, DiceRoller dice, SaveManager saves, Duration budget,
                                 InputStream in, PrintStream out, PrintStream err) {
        return runSession(client, dice, saves, budget, in, out, err, EvalMain::traceFor);
    }

    /** Builds the trace of one input (tests export to memory instead of the request's OTLP settings). */
    interface TraceFactory {
        EvalTrace forInput(Request request, PrintStream err);
    }

    /** Whether {@value #TRACE_DIAGNOSTICS} is exactly 1. */
    static boolean traceDiagnostics(EnvConfig config) {
        return "1".equals(config.get(TRACE_DIAGNOSTICS).orElse(""));
    }

    static int runSession(LLMClient client, DiceRoller dice, SaveManager saves, Duration budget,
                          InputStream in, PrintStream out, PrintStream err, TraceFactory traces) {
        return runSession(client, dice, saves, budget, in, out, err, traces, false);
    }

    /**
     * As {@link #runSession(LLMClient, DiceRoller, SaveManager, Duration, InputStream, PrintStream, PrintStream)},
     * with the trace factory and, if {@code narrationDiagnostics}, the Narrator's rejection reasons on each
     * input's span.
     */
    static int runSession(LLMClient client, DiceRoller dice, SaveManager saves, Duration budget,
                          InputStream in, PrintStream out, PrintStream err, TraceFactory traces,
                          boolean narrationDiagnostics) {
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(traces, "traces");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        PrintStream systemOut = System.out;
        System.setOut(err);
        ActiveTrace active = new ActiveTrace();
        try (TimeBudgetLlmClient budgeted = new TimeBudgetLlmClient(client, budget)) {
            LLMClient traced = new TracingLlmClient(budgeted, active, client.providerName(), model(client));
            GameController controller = new GameController(traced, dice, saves);
            TracingCommandObserver tools = new TracingCommandObserver(active);
            controller.setCommandObserver(tools);
            if (narrationDiagnostics) {
                controller.setNarrationRejectionObserver(active::narrationRejected);
            }
            ByteArrayOutputStream printed = new ByteArrayOutputStream();
            CliGameView view = CliGameView.forEvaluation(controller, new PrintStream(printed, true, StandardCharsets.UTF_8));
            controller.addView(view);
            if (controller.newGame(PLAYER_NAME, PLAYER_CLASS, PLAYER_STATS) == null) {
                throw new IllegalStateException("the evaluation character could not be created");
            }
            controller.startGame();
            printed.reset();
            err.println("Evaluation session ready: " + PLAYER_NAME + " the warrior at the "
                    + controller.getState().currentLocation().getName() + ", model " + describe(client) + ".");

            BufferedReader requests = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            PrintWriter answers = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8), false);
            String line;
            while ((line = requests.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                Request request = Request.parse(line);
                budgeted.startInput();
                boolean exported = play(request, traces.forInput(request, err), view, tools, active, err);
                String output = printed.toString(StandardCharsets.UTF_8).stripTrailing();
                printed.reset();
                if (budgeted.budgetExhausted()) {
                    output = (output.isEmpty() ? "" : output + "\n") + budgetNotice(budget);
                }
                JsonObject answer = new JsonObject();
                answer.addProperty("id", request.id());
                answer.addProperty("output", output);
                answer.addProperty("telemetry_export_ok", exported);
                answers.write(GSON.toJson(answer));
                answers.write('\n');
                answers.flush();
                if (answers.checkError()) {
                    err.println("Evaluation failed: the answer could not be written (the runner closed the pipe).");
                    return EXIT_FAILURE;
                }
            }
            return EXIT_OK;
        } catch (ProtocolException wrongLine) {
            err.println("Evaluation failed: " + wrongLine.getMessage());
            return EXIT_FAILURE;
        } catch (IOException | RuntimeException failure) {
            err.println("Evaluation failed: " + failure.getClass().getSimpleName()
                    + (failure.getMessage() == null ? "" : ": " + failure.getMessage()));
            return EXIT_FAILURE;
        } finally {
            System.setOut(systemOut);
        }
    }

    /**
     * Plays one input inside its own trace and reports whether the trace was delivered. A failure of the game
     * is passed on after the spans have ended.
     */
    private static boolean play(Request request, EvalTrace inputTrace, CliGameView view, TracingCommandObserver tools,
                                ActiveTrace active, PrintStream err) {
        try (EvalTrace trace = inputTrace) {
            Span root = trace.tracer().spanBuilder(ROOT_SPAN)
                    .setSpanKind(SpanKind.INTERNAL)
                    .setAttribute(TracingLlmClient.OPERATION, "invoke_agent")
                    .startSpan();
            active.set(trace.tracer(), root);
            try (Scope ignored = root.makeCurrent()) {
                view.handleLine(request.input());
                root.setStatus(StatusCode.OK);
            } catch (RuntimeException failure) {
                root.setStatus(StatusCode.ERROR, failure.getClass().getSimpleName());
                throw failure;
            } finally {
                tools.endOpenSpans();
                root.end();
                active.clear();
            }
            boolean delivered = trace.delivered();
            if (trace.enabled() && !delivered) {
                err.println("Evaluation: trace export for input " + request.id()
                        + " was not confirmed; answering with the actual output.");
            }
            return delivered;
        }
    }

    private static EvalTrace traceFor(Request request, PrintStream err) {
        if (request.otlp() == null) {
            err.println("Evaluation: input " + request.id() + " has no OTLP settings; its trace is not exported.");
            return EvalTrace.disabled();
        }
        try {
            return EvalTrace.fromSettings(request.otlp());
        } catch (IllegalArgumentException unusable) {
            err.println("Evaluation: input " + request.id() + " has unusable OTLP settings (" + unusable.getMessage()
                    + "); its trace is not exported.");
            return EvalTrace.disabled();
        }
    }

    /** The notice added to an answer whose model time budget ran out. */
    static String budgetNotice(Duration budget) {
        return "(The model time budget for this input (" + budget.toSeconds() + " s) ran out, so the rest of this"
                + " turn used the game's pre-written text instead of the model.)";
    }

    private static String model(LLMClient client) {
        return client instanceof OpenAiCompatibleClient http ? http.getModel() : null;
    }

    private static String describe(LLMClient client) {
        String model = model(client);
        return client.isAvailable() ? client.providerName() + (model == null ? "" : " (" + model + ")") : "offline";
    }

    /** One request line: its id, its input and its OTLP settings ({@code null} if it has none). */
    record Request(String id, String input, JsonObject otlp) {

        static Request parse(String line) throws ProtocolException {
            JsonElement parsed;
            try {
                parsed = JsonParser.parseString(line);
            } catch (JsonParseException notJson) {
                throw new ProtocolException("an input line is not JSON");
            }
            if (!parsed.isJsonObject()) {
                throw new ProtocolException("an input line is not a JSON object");
            }
            JsonObject object = parsed.getAsJsonObject();
            String id = string(object, "id");
            if (id == null) {
                throw new ProtocolException("an input line has no string id");
            }
            String input = string(object, "input");
            if (input == null) {
                throw new ProtocolException("input " + id + " has no text input");
            }
            JsonElement otlp = object.get("otlp");
            return new Request(id, input, otlp != null && otlp.isJsonObject() ? otlp.getAsJsonObject() : null);
        }

        private static String string(JsonObject object, String name) {
            JsonElement value = object.get(name);
            return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                    ? value.getAsString() : null;
        }
    }

    /** A line that is not a valid request; the message never contains the line itself. */
    static final class ProtocolException extends Exception {
        ProtocolException(String message) {
            super(message);
        }
    }
}
