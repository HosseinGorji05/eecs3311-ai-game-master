package evaluation;

import engine.core.DiceRoller;
import engine.persistence.SaveManager;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.trace.data.SpanData;
import llm.ScriptedLLMClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import presentation.EnvConfig;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 3 improvement 4: when the {@link agent.Narrator} rejects the model's narration, the exact rule it broke
 * (e.g. {@code HIT_MISS: it says "strike" but no attack hit}) is recorded as {@code narration.rejected_reason}
 * on the input's {@code invoke_agent} span, one entry per rejected reply, while the player still sees only
 * "(The narration is pre-written. Reason: invalid output.)". KUMA 0.3.10 keeps only allowlisted span attributes
 * and marks a trace with any other attribute partial, so this is local diagnostics behind
 * {@value EvalMain#TRACE_DIAGNOSTICS}=1, off by default.
 *
 * <p>Each free-text input asks the scripted model to interpret it (a {@code look}) and then to narrate; a
 * rejected narration is asked for once more. "strike" with no attack is the HIT_MISS false hit of Case 01.
 */
class EvalNarrationRejectionTraceTest {

    private static final AttributeKey<List<String>> REJECTED = AttributeKey.stringArrayKey("narration.rejected_reason");
    private static final String LOOK = "{\"actions\":[{\"type\":\"look\",\"target\":null}]}";
    private static final String GOOD_TEXT = "You stand by the old well. The square is quiet around you.";
    private static final String GOOD = narration(GOOD_TEXT);
    private static final String STRIKE = narration("You strike the rim of the old well. Nothing stirs in the square.");
    private static final String HIT_MISS = "HIT_MISS: it says \"strike\" but no attack hit";
    private static final String NOTICE = "(The narration is pre-written. Reason: invalid output.)";
    private static final String INPUT = "have a look around";

    @TempDir
    Path saves;

    private final RecordingExporter exporter = new RecordingExporter();
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private static String narration(String text) {
        return "{\"narration\":\"" + text + "\"}";
    }

    private List<String> play(boolean diagnostics, List<String> replies, String... inputs) {
        ScriptedLLMClient model = new ScriptedLLMClient(replies);
        int exit = EvalMain.runSession(model, new DiceRoller(42), new SaveManager(saves), EvalMain.LLM_BUDGET,
                new ByteArrayInputStream(EvalMainTest.requests(inputs).getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (request, err) -> EvalTrace.withExporter(exporter), diagnostics);
        assertEquals(EvalMain.EXIT_OK, exit);
        assertFalse(model.isAvailable(), "every scripted reply was used");
        return out.toString(StandardCharsets.UTF_8).lines()
                .map(line -> JsonParser.parseString(line).getAsJsonObject().get("output").getAsString()).toList();
    }

    private List<SpanData> roots() {
        return exporter.spans().stream().filter(span -> span.getName().equals(EvalMain.ROOT_SPAN)).toList();
    }

    private List<SpanData> others() {
        return exporter.spans().stream().filter(span -> !span.getName().equals(EvalMain.ROOT_SPAN)).toList();
    }

    @Test
    void aRejectedNarrationPutsItsExactReasonOnTheTurnSpan() {
        List<String> outputs = play(true, List.of(LOOK, STRIKE, STRIKE), INPUT);

        assertEquals(1, roots().size());
        assertEquals(List.of(HIT_MISS, HIT_MISS), roots().get(0).getAttributes().get(REJECTED),
                "both rejected replies, in order, with the rule and the word");
        assertTrue(outputs.get(0).contains(NOTICE), "the player-facing notice is unchanged: " + outputs.get(0));
        assertFalse(outputs.get(0).contains("HIT_MISS"), "the rule stays out of the answer: " + outputs.get(0));
        others().forEach(span -> assertNull(span.getAttributes().get(REJECTED), span.getName()));
    }

    @Test
    void anAcceptedNarrationRecordsNoReason() {
        List<String> outputs = play(true, List.of(LOOK, GOOD), INPUT);

        assertNull(roots().get(0).getAttributes().get(REJECTED));
        assertTrue(outputs.get(0).endsWith(GOOD_TEXT), outputs.get(0));
        assertFalse(outputs.get(0).contains("pre-written"), outputs.get(0));
    }

    @Test
    void aRejectedReplyFollowedByAnAcceptedOneRecordsOnlyTheRejectedOne() {
        List<String> outputs = play(true, List.of(LOOK, STRIKE, GOOD), INPUT);

        assertEquals(List.of(HIT_MISS), roots().get(0).getAttributes().get(REJECTED),
                "the extra model call of the turn is explained");
        assertTrue(outputs.get(0).endsWith(GOOD_TEXT), outputs.get(0));
        assertFalse(outputs.get(0).contains("pre-written"), outputs.get(0));
    }

    @Test
    void eachInputRecordsOnlyItsOwnRejections() {
        play(true, List.of(LOOK, STRIKE, STRIKE, LOOK, GOOD), INPUT, INPUT);

        assertEquals(2, roots().size());
        assertEquals(List.of(HIT_MISS, HIT_MISS), roots().get(0).getAttributes().get(REJECTED));
        assertNull(roots().get(1).getAttributes().get(REJECTED), "the second input's narration was accepted");
    }

    @Test
    void withoutTheSwitchNothingIsRecordedSoKumaTracesStayComplete() {
        List<String> outputs = play(false, List.of(LOOK, STRIKE, STRIKE), INPUT);

        exporter.spans().forEach(span -> assertNull(span.getAttributes().get(REJECTED), span.getName()));
        assertTrue(outputs.get(0).contains(NOTICE), outputs.get(0));
    }

    @Test
    void theSwitchIsOnOnlyForExactlyOne() {
        assertTrue(EvalMain.traceDiagnostics(config(Map.of(EvalMain.TRACE_DIAGNOSTICS, "1"))));
        assertFalse(EvalMain.traceDiagnostics(config(Map.of(EvalMain.TRACE_DIAGNOSTICS, "true"))));
        assertFalse(EvalMain.traceDiagnostics(config(Map.of(EvalMain.TRACE_DIAGNOSTICS, "0"))));
        assertFalse(EvalMain.traceDiagnostics(config(Map.of())));
    }

    @Test
    void theSessionSaysOnStandardErrorWhenTheSwitchIsOn() {
        assertTrue(runOffline(Map.of(EvalMain.TRACE_DIAGNOSTICS, "1")).contains(EvalMain.TRACE_DIAGNOSTICS + "=1"));
        assertFalse(runOffline(Map.of()).contains(EvalMain.TRACE_DIAGNOSTICS));
    }

    private static EnvConfig config(Map<String, String> environment) {
        return new EnvConfig(Map.of(), environment);
    }

    private String runOffline(Map<String, String> extra) {
        Map<String, String> environment = new java.util.HashMap<>(extra);
        environment.put(EvalMain.ALLOW_OFFLINE, "1");
        environment.put(EnvConfig.LLM_PROVIDER, "offline");
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int exit = EvalMain.run(null, 1L, config(environment), new ByteArrayInputStream(new byte[0]),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        assertEquals(EvalMain.EXIT_OK, exit);
        return err.toString(StandardCharsets.UTF_8);
    }
}
