package evaluation;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The tracer and the {@code invoke_agent} span of the input being played, shared by {@link TracingLlmClient},
 * {@link TracingCommandObserver} and, with trace diagnostics on, the Narrator's rejection observer. Between
 * inputs (and before the first one) it is a no-op tracer and an invalid span, so nothing done then is
 * recorded: the KUMA receiver only accepts spans while an input's step lease is open.
 *
 * <p>The session plays one input at a time on one thread, so plain fields are enough.
 */
final class ActiveTrace {

    /**
     * The turn span's list of the Narrator's exact rejection reasons, one per rejected reply, in order. Not on
     * KUMA 0.3.10's attribute allowlist (the receiver drops it and marks the trace partial), so it is only
     * recorded with {@value EvalMain#TRACE_DIAGNOSTICS}=1.
     */
    static final AttributeKey<List<String>> NARRATION_REJECTED_REASON =
            AttributeKey.stringArrayKey("narration.rejected_reason");

    private static final Tracer NO_TRACE = OpenTelemetry.noop().getTracer(EvalTrace.SCOPE);

    private Tracer tracer = NO_TRACE;
    private Span turn = Span.getInvalid();
    private final List<String> narrationRejections = new ArrayList<>();

    /** The current input's tracer, or a no-op tracer between inputs. */
    Tracer tracer() {
        return tracer;
    }

    /** Starts an input: its tracer and its {@code invoke_agent} span. */
    void set(Tracer tracer, Span turn) {
        this.tracer = Objects.requireNonNull(tracer, "tracer");
        this.turn = Objects.requireNonNull(turn, "turn");
        narrationRejections.clear();
    }

    void clear() {
        this.tracer = NO_TRACE;
        this.turn = Span.getInvalid();
        narrationRejections.clear();
    }

    /** Adds one rejection reason to the current input's span (between inputs it goes nowhere). */
    void narrationRejected(String reason) {
        narrationRejections.add(String.valueOf(reason));
        turn.setAttribute(NARRATION_REJECTED_REASON, List.copyOf(narrationRejections));
    }
}
