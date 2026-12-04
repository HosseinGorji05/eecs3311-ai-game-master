package evaluation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import engine.core.DiceRoller;
import engine.persistence.SaveManager;
import llm.LLMClient;
import llm.LlmRequest;
import llm.LlmResponse;
import llm.ScriptedLLMClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import presentation.CliGameView;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The evaluation session's protocol and state, offline: one JSON answer per input with the same id, one game
 * for the whole session, only JSON on standard output, and the evaluation-mode answers. No network, key or
 * .env is used; traces go to memory or nowhere.
 */
class EvalMainTest {

    @TempDir
    Path saves;

    private final ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
    private RecordingExporter exporter;

    /** One request line without OTLP settings. */
    static String request(String id, String input) {
        JsonObject request = new JsonObject();
        request.addProperty("id", id);
        request.addProperty("input", input);
        return request.toString();
    }

    /** Requests numbered 1, 2, ... for the inputs. */
    static String requests(String... inputs) {
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < inputs.length; i++) {
            lines.append(request(String.valueOf(i + 1), inputs[i])).append('\n');
        }
        return lines.toString();
    }

    private int session(LLMClient client, Duration budget, String stdin) {
        exporter = new RecordingExporter();
        return EvalMain.runSession(client, new DiceRoller(42), new SaveManager(saves), budget,
                new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8),
                (request, err) -> EvalTrace.withExporter(exporter));
    }

    private int offline(String stdin) {
        return session(new ScriptedLLMClient(List.of()), EvalMain.LLM_BUDGET, stdin);
    }

    /** The answers on standard output; fails if any line is not a JSON object. */
    private List<JsonObject> answers() {
        List<JsonObject> answers = new ArrayList<>();
        String out = outBytes.toString(StandardCharsets.UTF_8);
        if (out.isEmpty()) {
            return answers;
        }
        assertTrue(out.endsWith("\n"), "every answer ends its line");
        for (String line : out.split("\n", -1)) {
            if (!line.isEmpty()) {
                answers.add(JsonParser.parseString(line).getAsJsonObject());
            }
        }
        return answers;
    }

    private String output(int index) {
        return answers().get(index).get("output").getAsString();
    }

    private String err() {
        return errBytes.toString(StandardCharsets.UTF_8);
    }

    @Test
    void everyInputGetsOneAnswerWithItsIdInOrder() {
        assertEquals(EvalMain.EXIT_OK, offline(requests("look", "inventory", "help")));

        List<JsonObject> answers = answers();
        assertEquals(3, answers.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(String.valueOf(i + 1), answers.get(i).get("id").getAsString());
            assertTrue(answers.get(i).has("output"));
            assertTrue(answers.get(i).has("telemetry_export_ok"));
        }
    }

    @Test
    void theAnswerHasExactlyTheProtocolFields() {
        offline(requests("look"));

        assertEquals(java.util.Set.of("id", "output", "telemetry_export_ok"), answers().get(0).keySet());
    }

    @Test
    void theGameStartsWithAriaTheWarriorInTheVillageSquare() {
        offline(requests("look", "inventory", "quests"));

        assertTrue(output(0).contains("Village Square"), output(0));
        assertTrue(output(1).contains("sword"), output(1));
        assertTrue(output(2).contains("Aria: "), output(2));
        assertTrue(output(2).contains("Recover the village relic (main quest, active)"), output(2));
        assertTrue(err().contains("Evaluation session ready: Aria the warrior at the Village Square"), err());
    }

    @Test
    void theStartScreenIsNotPartOfTheFirstAnswer() {
        offline(requests("inventory"));

        assertFalse(output(0).contains("Visited:"), output(0));
    }

    @Test
    void theGameIsKeptAcrossInputs() {
        offline(requests("go north", "take shed key", "go south", "inventory", "journal"));

        assertTrue(output(0).contains("Tavern"), output(0));
        assertTrue(output(1).toLowerCase().contains("shed key"), output(1));
        assertTrue(output(3).contains("shed key"), "the key taken two inputs earlier is still carried: " + output(3));
        assertTrue(output(4).contains("Tavern"), "the story memory remembers the visit: " + output(4));
    }

    @Test
    void standardOutputCarriesOnlyJsonAndMultiLineOutputStaysOneLine() {
        offline(requests("help", "map"));

        String out = outBytes.toString(StandardCharsets.UTF_8);
        assertEquals(2, out.split("\n").length, "two inputs, two lines: " + out);
        assertTrue(output(0).contains("\n"), "help prints several lines, kept inside one JSON string");
    }

    @Test
    void systemOutIsRestoredAfterTheSession() {
        PrintStream before = System.out;

        offline(requests("look"));

        assertSame(before, System.out);
    }

    @Test
    void quitAndExitAnswerAndTheSessionStaysOpen() {
        offline(requests("quit", "exit", "look"));

        assertTrue(output(0).contains(CliGameView.EVAL_QUIT), output(0));
        assertTrue(output(1).contains(CliGameView.EVAL_QUIT), output(1));
        assertTrue(output(2).contains("Village Square"), "the game goes on: " + output(2));
        assertFalse(output(0).contains("Goodbye"), output(0));
    }

    @Test
    void newIsRefused() {
        offline(requests("new", "inventory"));

        assertTrue(output(0).contains(CliGameView.EVAL_NO_NEW), output(0));
        assertTrue(output(1).contains("sword"), "still the same character: " + output(1));
    }

    @Test
    void savingOverAnExistingSaveIsNotDoneAndReadsNoFurtherInput() {
        offline(requests("save run1", "save run1", "look"));

        assertTrue(output(0).contains("Game saved."), output(0));
        assertTrue(output(1).contains(CliGameView.evalNotSaved("run1")), output(1));
        assertTrue(output(2).contains("Village Square"), "the next input is played, not taken as yes or no: " + output(2));
        assertEquals(3, answers().size());
        assertTrue(Files.exists(saves.resolve("run1.json")));
    }

    @Test
    void loadingAMissingSaveGivesTheNormalError() {
        offline(requests("load nothing-here"));

        assertTrue(output(0).contains("Could not load"), output(0));
    }

    @Test
    void anEmptyInputAnswersWithAHint() {
        offline(requests("   "));

        assertTrue(output(0).contains(CliGameView.EVAL_EMPTY), output(0));
    }

    @Test
    void noInputMeansExitZeroAndNoOutput() {
        assertEquals(EvalMain.EXIT_OK, offline(""));
        assertEquals("", outBytes.toString(StandardCharsets.UTF_8));
    }

    @Test
    void aLineThatIsNotJsonEndsTheSessionWithExitOneAfterTheEarlierAnswers() {
        assertEquals(EvalMain.EXIT_FAILURE, offline(request("1", "look") + "\nnot json\n" + request("3", "look") + "\n"));

        assertEquals(1, answers().size());
        assertTrue(err().contains("Evaluation failed: an input line is not JSON"), err());
        assertFalse(err().contains("not json"), "the rejected line is not echoed: " + err());
    }

    @Test
    void aRequestWithoutIdOrInputEndsTheSessionWithExitOne() {
        assertEquals(EvalMain.EXIT_FAILURE, offline("{\"input\":\"look\"}\n"));
        assertTrue(err().contains("no string id"), err());

        errBytes.reset();
        outBytes.reset();
        assertEquals(EvalMain.EXIT_FAILURE, offline("{\"id\":\"1\",\"input\":42}\n"));
        assertTrue(err().contains("input 1 has no text input"), err());
        assertEquals("", outBytes.toString(StandardCharsets.UTF_8));
    }

    /** A line that is JSON but not a request object ends the session after the answers already given. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "[\"look\"]                        | an input line is not a JSON object",
        "\"look\"                          | an input line is not a JSON object",
        "42                                | an input line is not a JSON object",
        "{\"id\":5,\"input\":\"look\"}       | an input line has no string id",
        "{\"id\":null,\"input\":\"look\"}    | an input line has no string id",
        "{\"id\":\"2\",\"input\":null}       | input 2 has no text input",
    })
    void aRequestOfTheWrongShapeEndsTheSessionWithExitOne(String line, String reason) {
        assertEquals(EvalMain.EXIT_FAILURE, offline(request("1", "look") + "\n" + line + "\n" + request("3", "look") + "\n"));

        assertEquals(1, answers().size(), "only the answer before the bad line");
        assertTrue(err().contains("Evaluation failed: " + reason), err());
    }

    @Test
    void blankLinesBetweenRequestsGetNoAnswerAndOtlpThatIsNoObjectIsIgnored() {
        String otlpText = "{\"id\":\"2\",\"input\":\"look\",\"otlp\":\"http://example.invalid\"}";

        assertEquals(EvalMain.EXIT_OK, offline(request("1", "look") + "\n\n   \n" + otlpText + "\n"));

        assertEquals(List.of("1", "2"), answers().stream().map(answer -> answer.get("id").getAsString()).toList());
    }

    @Test
    void nonAsciiTextIsWrittenAsUtf8() {
        offline(requests("say café"));

        String raw = outBytes.toString(StandardCharsets.UTF_8);
        assertFalse(raw.contains("�"), raw);
    }

    @Test
    void theRealTraceFactoryWithoutOtlpSettingsAnswersWithExportNotConfirmed() {
        int code = EvalMain.runSession(new ScriptedLLMClient(List.of()), new DiceRoller(1), new SaveManager(saves),
                EvalMain.LLM_BUDGET, new ByteArrayInputStream(requests("look").getBytes(StandardCharsets.UTF_8)),
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        assertEquals(EvalMain.EXIT_OK, code);
        assertFalse(answers().get(0).get("telemetry_export_ok").getAsBoolean());
        assertTrue(output(0).contains("Village Square"));
        assertTrue(err().contains("has no OTLP settings"), err());
    }

    @Test
    void unusableOtlpSettingsStillGiveTheAnswerWithExportNotConfirmed() {
        String line = "{\"id\":\"1\",\"input\":\"look\",\"otlp\":{\"OTEL_EXPORTER_OTLP_TRACES_ENDPOINT\":"
                + "\"http://127.0.0.1:9/v1/traces\",\"OTEL_EXPORTER_OTLP_TRACES_PROTOCOL\":\"grpc\","
                + "\"OTEL_EXPORTER_OTLP_TRACES_HEADERS\":\"Authorization=Bearer secret-token-value\"}}\n";
        int code = EvalMain.runSession(new ScriptedLLMClient(List.of()), new DiceRoller(1), new SaveManager(saves),
                EvalMain.LLM_BUDGET, new ByteArrayInputStream(line.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        assertEquals(EvalMain.EXIT_OK, code);
        assertFalse(answers().get(0).get("telemetry_export_ok").getAsBoolean());
        assertTrue(err().contains("not http/protobuf"), err());
        assertFalse(err().contains("secret-token-value"), "the bearer token is never printed");
    }

    @Test
    void exportIsConfirmedOnlyWhenEveryExportSucceeded() {
        offline(requests("look"));
        assertTrue(answers().get(0).get("telemetry_export_ok").getAsBoolean());

        outBytes.reset();
        RecordingExporter failing = new RecordingExporter(true);
        EvalMain.runSession(new ScriptedLLMClient(List.of()), new DiceRoller(1), new SaveManager(saves),
                EvalMain.LLM_BUDGET, new ByteArrayInputStream(requests("look").getBytes(StandardCharsets.UTF_8)),
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8),
                (request, err) -> EvalTrace.withExporter(failing));
        assertFalse(answers().get(0).get("telemetry_export_ok").getAsBoolean());
        assertTrue(output(0).contains("Village Square"), "the actual answer is still returned");
        assertTrue(err().contains("was not confirmed"), err());
    }

    @Test
    void whenTheModelTimeBudgetRunsOutTheTurnFallsBackAndTheAnswerSaysSo() {
        LLMClient slow = new LLMClient() {
            @Override
            public LlmResponse complete(LlmRequest request) {
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return new LlmResponse(null, false, "interrupted");
                }
                return new LlmResponse("{}", true, null);
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public String providerName() {
                return "slow";
            }
        };
        Duration budget = Duration.ofMillis(150);
        long start = System.nanoTime();

        assertEquals(EvalMain.EXIT_OK, session(slow, budget, requests("go north", "look")));

        assertTrue(System.nanoTime() - start < 1_900_000_000L, "the slow call was cut off, not waited for");
        assertTrue(output(0).contains("Tavern"), "the keyword parser played the move: " + output(0));
        assertTrue(output(0).contains("Basic-command mode"), "the fallback notice stays: " + output(0));
        assertTrue(output(0).endsWith(EvalMain.budgetNotice(budget)), output(0));
    }
}
