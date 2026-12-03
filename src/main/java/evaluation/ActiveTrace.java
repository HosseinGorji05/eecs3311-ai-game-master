package evaluation;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;

import java.util.Objects;

/**
 * The tracer of the input being played, shared by {@link TracingLlmClient} and {@link TracingCommandObserver}.
 * Between inputs (and before the first one) it is a no-op tracer, so nothing done then is recorded: the KUMA
 * receiver only accepts spans while an input's step lease is open.
 *
 * <p>The session plays one input at a time on one thread, so a plain field is enough.
 */
final class ActiveTrace {

    private static final Tracer NO_TRACE = OpenTelemetry.noop().getTracer(EvalTrace.SCOPE);

    private Tracer tracer = NO_TRACE;

    /** The current input's tracer, or a no-op tracer between inputs. */
    Tracer tracer() {
        return tracer;
    }

    void set(Tracer tracer) {
        this.tracer = Objects.requireNonNull(tracer, "tracer");
    }

    void clear() {
        this.tracer = NO_TRACE;
    }
}
