package evaluation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import java.time.Duration;
import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

/**
 * Owns the trace export of one input in the persistent evaluation session (a Gson port of the KUMA course
 * template's {@code EvalTrace}). The runner sends fresh OTLP settings with every input; this class builds an
 * OTLP/HTTP exporter for exactly those settings, exports each span as soon as it ends, and
 * {@link #delivered()} checks that every export really succeeded before the answer is sent. The bearer token
 * only goes into the exporter's header: it is never printed or put in a span.
 *
 * <p>Without usable settings (none sent, or not the runner's {@code http/protobuf} with one bearer header) the
 * trace is {@linkplain #disabled() disabled}: spans go nowhere and {@link #delivered()} is {@code false}, so
 * the answer honestly reports {@code telemetry_export_ok: false}.
 */
final class EvalTrace implements AutoCloseable {

    /** The instrumentation scope of every span the session records. */
    static final String SCOPE = "ai-game-master.evaluation";
    static final String ENDPOINT = "OTEL_EXPORTER_OTLP_TRACES_ENDPOINT";
    static final String PROTOCOL = "OTEL_EXPORTER_OTLP_TRACES_PROTOCOL";
    static final String HEADERS = "OTEL_EXPORTER_OTLP_TRACES_HEADERS";
    private static final String AUTHORIZATION = "Authorization=";
    private static final Duration EXPORT_TIMEOUT = Duration.ofSeconds(3);
    private static final long FLUSH_SECONDS = 4;
    /** service.name is on KUMA's resource allowlist; the SDK's default resource adds only telemetry.sdk.*. */
    private static final Resource RESOURCE = Resource.getDefault()
            .merge(Resource.create(Attributes.of(AttributeKey.stringKey("service.name"), "ai-game-master")));

    private final SdkTracerProvider provider;
    private final CheckedExporter exporter;

    private EvalTrace(SpanExporter delegate) {
        if (delegate == null) {
            this.provider = null;
            this.exporter = null;
        } else {
            this.exporter = new CheckedExporter(delegate);
            this.provider = SdkTracerProvider.builder()
                    .setResource(RESOURCE)
                    .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                    .build();
        }
    }

    /** A trace that records nothing and is never delivered. */
    static EvalTrace disabled() {
        return new EvalTrace(null);
    }

    /**
     * A trace exporting to the input's OTLP settings.
     *
     * @throws IllegalArgumentException if the settings are not the runner's (the message names no value)
     */
    static EvalTrace fromSettings(JsonObject settings) {
        return new EvalTrace(exporterFor(settings));
    }

    /** A trace exporting to the given exporter (tests use an in-memory one). */
    static EvalTrace withExporter(SpanExporter exporter) {
        return new EvalTrace(Objects.requireNonNull(exporter, "exporter"));
    }

    private static SpanExporter exporterFor(JsonObject settings) {
        if (settings == null) {
            throw new IllegalArgumentException("no OTLP settings");
        }
        String endpoint = text(settings, ENDPOINT);
        String protocol = text(settings, PROTOCOL);
        String headers = text(settings, HEADERS);
        if (!"http/protobuf".equals(protocol)) {
            throw new IllegalArgumentException("the OTLP protocol is not http/protobuf");
        }
        if (headers == null || !headers.startsWith(AUTHORIZATION + "Bearer ") || headers.indexOf(',') >= 0) {
            throw new IllegalArgumentException("the OTLP headers are not one bearer authorization");
        }
        if (endpoint == null || !(endpoint.startsWith("http://") || endpoint.startsWith("https://"))) {
            throw new IllegalArgumentException("the OTLP endpoint is not an http(s) URL");
        }
        return OtlpHttpSpanExporter.builder()
                .setEndpoint(endpoint)
                .addHeader("Authorization", headers.substring(AUTHORIZATION.length()))
                .setTimeout(EXPORT_TIMEOUT)
                .build();
    }

    private static String text(JsonObject settings, String name) {
        JsonElement value = settings.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }

    /** Whether spans are exported at all. */
    boolean enabled() {
        return provider != null;
    }

    /** The tracer for this input's spans (a no-op tracer when disabled). */
    Tracer tracer() {
        return provider != null ? provider.get(SCOPE) : OpenTelemetry.noop().getTracer(SCOPE);
    }

    /**
     * Flushes and reports whether every span ended so far was exported successfully (and at least one was).
     * Call it after the input's spans have ended and before answering; it waits a few seconds at most.
     */
    boolean delivered() {
        if (provider == null) {
            return false;
        }
        boolean flushed = provider.forceFlush().join(FLUSH_SECONDS, TimeUnit.SECONDS).isSuccess();
        return flushed && !exporter.exports.isEmpty()
                && CompletableResultCode.ofAll(exporter.exports).join(FLUSH_SECONDS, TimeUnit.SECONDS).isSuccess();
    }

    @Override
    public void close() {
        if (provider != null) {
            provider.shutdown().join(FLUSH_SECONDS, TimeUnit.SECONDS);
        }
    }

    /** Remembers the result of every export, so {@link #delivered()} can check them all. */
    private static final class CheckedExporter implements SpanExporter {

        private final SpanExporter delegate;
        private final Collection<CompletableResultCode> exports = new ConcurrentLinkedQueue<>();

        CheckedExporter(SpanExporter delegate) {
            this.delegate = delegate;
        }

        @Override
        public CompletableResultCode export(Collection<SpanData> spans) {
            CompletableResultCode result = delegate.export(spans);
            exports.add(result);
            return result;
        }

        @Override
        public CompletableResultCode flush() {
            return delegate.flush();
        }

        @Override
        public CompletableResultCode shutdown() {
            return delegate.shutdown();
        }
    }
}
