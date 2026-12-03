package evaluation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import llm.LLMClient;
import llm.LlmRequest;
import llm.LlmResponse;
import llm.OpenAiCompatibleClient;

import java.util.Objects;

/**
 * Records one model observation per {@link #complete} call, for KUMA. The game's own HTTP client
 * ({@link OpenAiCompatibleClient}, built on the JDK's {@code HttpClient}) is not covered by the OpenAI Java SDK
 * instrumentation the course template uses, so this decorator writes the span itself.
 *
 * <p>The span ({@code chat <model>}, kind CLIENT) carries only attributes the KUMA 0.3.10 receiver accepts:
 * {@code gen_ai.operation.name=chat}, {@code gen_ai.provider.name}, {@code gen_ai.request.model} (if known),
 * and the bodies {@code gen_ai.input.messages} (exactly the system and user messages the client sends) and
 * {@code gen_ai.output.messages} (the assistant's text). A failed call gets status ERROR and no output, so the
 * receiver records the output as not recorded instead of inventing one. Request settings such as max_tokens or
 * temperature are left out on purpose: they are not on the receiver's allowlist and would mark the trace
 * partial. A JSON-mode request that the client sends a second time (see {@link OpenAiCompatibleClient}) stays
 * one call and one span. A client that is not available is never called, so offline play records no model span.
 *
 * <p>Pattern role: <b>Decorator</b> of {@link LLMClient}.
 */
final class TracingLlmClient implements LLMClient {

    static final String OPERATION = "gen_ai.operation.name";
    static final String PROVIDER = "gen_ai.provider.name";
    static final String MODEL = "gen_ai.request.model";
    static final String INPUT_MESSAGES = "gen_ai.input.messages";
    static final String OUTPUT_MESSAGES = "gen_ai.output.messages";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final LLMClient delegate;
    private final ActiveTrace trace;
    private final String provider;
    private final String model;

    /**
     * @param provider the provider name for {@code gen_ai.provider.name}
     * @param model    the model ID for {@code gen_ai.request.model}, or {@code null} if there is none
     */
    TracingLlmClient(LLMClient delegate, ActiveTrace trace, String provider, String model) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.trace = Objects.requireNonNull(trace, "trace");
        this.provider = Objects.requireNonNull(provider, "provider");
        this.model = model;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        Objects.requireNonNull(request, "request");
        Span span = trace.tracer().spanBuilder(model == null ? "chat" : "chat " + model)
                .setSpanKind(SpanKind.CLIENT)
                .setAttribute(OPERATION, "chat")
                .setAttribute(PROVIDER, provider)
                .startSpan();
        try {
            if (model != null) {
                span.setAttribute(MODEL, model);
            }
            span.setAttribute(INPUT_MESSAGES, inputMessages(request));
            LlmResponse response = delegate.complete(request);
            if (response != null && response.isOk()) {
                span.setAttribute(OUTPUT_MESSAGES, outputMessages(response.getText()));
                span.setStatus(StatusCode.OK);
            } else {
                span.setStatus(StatusCode.ERROR, response == null ? "no response" : response.getError());
            }
            return response;
        } catch (RuntimeException failure) {
            span.setStatus(StatusCode.ERROR, failure.getClass().getSimpleName());
            throw failure;
        } finally {
            span.end();
        }
    }

    @Override
    public boolean isAvailable() {
        return delegate.isAvailable();
    }

    @Override
    public String providerName() {
        return delegate.providerName();
    }

    /** {@code [{"role":"system","content":...},{"role":"user","content":...}]}, as the client sends them. */
    static String inputMessages(LlmRequest request) {
        JsonArray messages = new JsonArray();
        messages.add(message("system", request.getSystemPrompt()));
        messages.add(message("user", request.getUserPrompt()));
        return GSON.toJson(messages);
    }

    /** {@code [{"role":"assistant","content":...}]}. */
    static String outputMessages(String text) {
        JsonArray messages = new JsonArray();
        messages.add(message("assistant", text));
        return GSON.toJson(messages);
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }
}
