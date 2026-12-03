package evaluation;

import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Test double: a span exporter that keeps every exported span in memory and outlives the per-input traces
 * (their shutdown does not clear it). With {@code fail}, every export reports failure.
 */
final class RecordingExporter implements SpanExporter {

    private final List<SpanData> spans = new ArrayList<>();
    private final boolean fail;

    RecordingExporter() {
        this(false);
    }

    RecordingExporter(boolean fail) {
        this.fail = fail;
    }

    @Override
    public synchronized CompletableResultCode export(Collection<SpanData> batch) {
        spans.addAll(batch);
        return fail ? CompletableResultCode.ofFailure() : CompletableResultCode.ofSuccess();
    }

    @Override
    public CompletableResultCode flush() {
        return CompletableResultCode.ofSuccess();
    }

    @Override
    public CompletableResultCode shutdown() {
        return CompletableResultCode.ofSuccess();
    }

    synchronized List<SpanData> spans() {
        return List.copyOf(spans);
    }
}
