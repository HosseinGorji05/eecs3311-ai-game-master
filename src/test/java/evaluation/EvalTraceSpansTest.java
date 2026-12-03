package evaluation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import engine.core.DiceRoller;
import engine.persistence.SaveManager;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.data.SpanData;
import llm.LLMClient;
import llm.LlmRequest;
import llm.LlmResponse;
import llm.ScriptedLLMClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The spans the evaluation session records, checked against the KUMA 0.3.10 trace receiver's rules
 * ({@code kuma/evidence/trace_mapping.py}): only allowlisted span attributes (anything else marks the trace
 * partial), tool bodies only on execute_tool spans, model bodies only on chat spans, and every span's parent
 * inside the same input (otherwise the receiver drops it).
 */
class EvalTraceSpansTest {

    /** Span attributes the receiver keeps on any span (gen_ai.usage.* and similar prefixes are not used). */
    private static final Set<String> ALLOWED_ANYWHERE = Set.of("gen_ai.operation.name", "gen_ai.provider.name",
            "gen_ai.request.model", "gen_ai.response.model", "gen_ai.system");
    private static final Set<String> TOOL_ONLY = Set.of("gen_ai.tool.name", "gen_ai.tool.call.arguments",
            "gen_ai.tool.call.result");
    private static final Set<String> MODEL_ONLY = Set.of("gen_ai.input.messages", "gen_ai.output.messages");
    private static final Set<String> RESOURCE_ALLOWED = Set.of("service.name", "service.version",
            "telemetry.sdk.language", "telemetry.sdk.name", "telemetry.sdk.version", "deployment.environment.name");

    @TempDir
    Path saves;

    private final RecordingExporter exporter = new RecordingExporter();
    private final ByteArrayOutputStream outBytes = new ByteArrayOutputStream();

    private List<SpanData> play(LLMClient client, String... inputs) {
        EvalMain.runSession(client, new DiceRoller(42), new SaveManager(saves), EvalMain.LLM_BUDGET,
                new ByteArrayInputStream(EvalMainTest.requests(inputs).getBytes(StandardCharsets.UTF_8)),
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (request, err) -> EvalTrace.withExporter(exporter));
        return exporter.spans();
    }

    private static String operation(SpanData span) {
        return span.getAttributes().get(AttributeKey.stringKey("gen_ai.operation.name"));
    }

    private static String attribute(SpanData span, String key) {
        return span.getAttributes().get(AttributeKey.stringKey(key));
    }

    private static List<SpanData> withOperation(List<SpanData> spans, String operation) {
        return spans.stream().filter(span -> operation.equals(operation(span))).collect(Collectors.toList());
    }

    /** A model that answers every request with the same (unusable) text, so every task asks it twice. */
    private static LLMClient answering(String text) {
        return new ScriptedLLMClient(Collections.nCopies(40, text));
    }

    @Test
    void everyAttributeIsOneTheReceiverKeeps() {
        List<SpanData> spans = play(answering("not what the game expects"), "go north", "flee", "talk to Marta");

        assertFalse(spans.isEmpty());
        for (SpanData span : spans) {
            for (AttributeKey<?> key : span.getAttributes().asMap().keySet()) {
                String name = key.getKey();
                String operation = operation(span);
                boolean allowed = ALLOWED_ANYWHERE.contains(name)
                        || TOOL_ONLY.contains(name) && "execute_tool".equals(operation)
                        || MODEL_ONLY.contains(name) && "chat".equals(operation);
                assertTrue(allowed, "attribute " + name + " on " + span.getName() + " would make the trace partial");
            }
            for (AttributeKey<?> key : span.getResource().getAttributes().asMap().keySet()) {
                assertTrue(RESOURCE_ALLOWED.contains(key.getKey()), "resource attribute " + key.getKey());
            }
            assertTrue(span.getEvents().isEmpty(), "no events: their attributes would be filtered");
        }
    }

    @Test
    void eachInputHasOneRootSpanAndEverySpanHangsUnderItsInputsRoot() {
        List<SpanData> spans = play(answering("x"), "go north", "look");

        List<SpanData> roots = withOperation(spans, "invoke_agent");
        assertEquals(2, roots.size());
        for (SpanData root : roots) {
            assertEquals(EvalMain.ROOT_SPAN, root.getName());
            assertFalse(root.getParentSpanContext().isValid(), "a root has no parent");
            assertEquals(StatusCode.OK, root.getStatus().getStatusCode());
        }
        Map<String, SpanData> byId = spans.stream().collect(Collectors.toMap(SpanData::getSpanId, span -> span));
        for (SpanData span : spans) {
            if (span.getParentSpanContext().isValid()) {
                SpanData parent = byId.get(span.getParentSpanId());
                assertTrue(parent != null && "invoke_agent".equals(operation(parent)),
                        span.getName() + " must be a child of its input's root span");
                assertEquals(parent.getTraceId(), span.getTraceId());
            }
        }
        assertFalse(roots.get(0).getTraceId().equals(roots.get(1).getTraceId()), "one trace per input");
    }

    @Test
    void aModelCallIsOneChatSpanWithTheMessagesSentAndReceived() {
        List<SpanData> spans = play(answering("the model's reply"), "go north");

        List<SpanData> chats = withOperation(spans, "chat");
        assertFalse(chats.isEmpty());
        SpanData chat = chats.get(0);
        assertEquals(SpanKind.CLIENT, chat.getKind());
        assertEquals("scripted", attribute(chat, "gen_ai.provider.name"));
        assertNull(attribute(chat, "gen_ai.request.model"), "the scripted client has no model ID");
        JsonArray input = JsonParser.parseString(attribute(chat, "gen_ai.input.messages")).getAsJsonArray();
        assertEquals(2, input.size());
        assertEquals("system", input.get(0).getAsJsonObject().get("role").getAsString());
        assertEquals("user", input.get(1).getAsJsonObject().get("role").getAsString());
        assertTrue(input.get(1).getAsJsonObject().get("content").getAsString().contains("go north"));
        JsonArray output = JsonParser.parseString(attribute(chat, "gen_ai.output.messages")).getAsJsonArray();
        assertEquals("assistant", output.get(0).getAsJsonObject().get("role").getAsString());
        assertEquals("the model's reply", output.get(0).getAsJsonObject().get("content").getAsString());
        assertEquals(StatusCode.OK, chat.getStatus().getStatusCode());
    }

    @Test
    void aFailedModelCallHasNoOutputAndStatusError() {
        LLMClient failing = new LLMClient() {
            @Override
            public LlmResponse complete(LlmRequest request) {
                return new LlmResponse(null, false, "HTTP 500 (server error)");
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public String providerName() {
                return "deepseek";
            }
        };

        List<SpanData> chats = withOperation(play(failing, "look"), "chat");

        assertFalse(chats.isEmpty());
        for (SpanData chat : chats) {
            assertNull(attribute(chat, "gen_ai.output.messages"), "no output is invented");
            assertTrue(attribute(chat, "gen_ai.input.messages") != null);
            assertEquals(StatusCode.ERROR, chat.getStatus().getStatusCode());
        }
    }

    @Test
    void offlinePlayRecordsNoModelSpans() {
        List<SpanData> spans = play(new ScriptedLLMClient(List.of()), "go north");

        assertTrue(withOperation(spans, "chat").isEmpty());
        assertEquals(1, withOperation(spans, "execute_tool").size());
    }

    @Test
    void anExecutedCommandIsOneToolSpanWithItsProposalAndResult() {
        List<SpanData> tools = withOperation(play(new ScriptedLLMClient(List.of()), "go north"), "execute_tool");

        assertEquals(1, tools.size());
        SpanData move = tools.get(0);
        assertEquals("execute_tool move", move.getName());
        assertEquals("move", attribute(move, "gen_ai.tool.name"));
        JsonObject arguments = JsonParser.parseString(attribute(move, "gen_ai.tool.call.arguments")).getAsJsonObject();
        assertEquals("north", arguments.get("target").getAsString());
        assertFalse(arguments.has("second_target"));
        JsonObject result = JsonParser.parseString(attribute(move, "gen_ai.tool.call.result")).getAsJsonObject();
        assertTrue(result.get("success").getAsBoolean());
        assertTrue(result.get("message").getAsString().contains("Tavern"));
    }

    @Test
    void aRejectedCommandIsRecordedWithSuccessFalseAndTheEnginesReason() {
        List<SpanData> tools = withOperation(play(new ScriptedLLMClient(List.of()), "flee"), "execute_tool");

        assertEquals(1, tools.size());
        assertEquals("flee", attribute(tools.get(0), "gen_ai.tool.name"));
        assertEquals("{}", attribute(tools.get(0), "gen_ai.tool.call.arguments"));
        JsonObject result = JsonParser.parseString(attribute(tools.get(0), "gen_ai.tool.call.result")).getAsJsonObject();
        assertFalse(result.get("success").getAsBoolean());
        assertEquals("You are not in a fight.", result.get("message").getAsString());
        assertEquals(StatusCode.OK, tools.get(0).getStatus().getStatusCode(), "a refusal is the engine working");
    }

    @Test
    void cliWordsThatAreNotEngineCommandsRecordOnlyTheRootSpan() {
        List<SpanData> spans = play(new ScriptedLLMClient(List.of()), "map", "journal", "save slot1");

        assertEquals(3, spans.size());
        assertEquals(3, withOperation(spans, "invoke_agent").size());
    }

    @Test
    void nothingIsRecordedBeforeTheFirstInput() {
        List<SpanData> spans = play(answering("x"));

        assertTrue(spans.isEmpty(), "the game start makes no model call and no span");
    }
}
