package evaluation;

import llm.LLMClient;
import llm.LlmRequest;
import llm.LlmResponse;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;

/**
 * Gives every input of the evaluation session a time budget for model calls (KUMA's runner waits 120 seconds
 * for an answer; one turn can make several calls, each retried). Used in the evaluation session only.
 *
 * <p>{@link #startInput()} starts a new budget. While time is left, a call runs on a worker thread and is cut
 * off (interrupted, answered as failed) when the budget runs out. Once it has run out, {@link #isAvailable()}
 * is {@code false}, so every LLM task falls back to its deterministic code at once instead of calling the
 * model; {@link #budgetExhausted()} then tells the session to add a notice to the answer.
 *
 * <p>Pattern role: <b>Decorator</b> of {@link LLMClient}.
 */
final class TimeBudgetLlmClient implements LLMClient, AutoCloseable {

    static final String BUDGET_USED_UP = "time budget for this input used up";

    private final LLMClient delegate;
    private final long budgetNanos;
    private final LongSupplier clock;
    private final ExecutorService worker = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "llm-call");
        thread.setDaemon(true);
        return thread;
    });
    private long inputStart;
    private boolean exhausted;

    TimeBudgetLlmClient(LLMClient delegate, Duration budget) {
        this(delegate, budget, System::nanoTime);
    }

    /** With its own clock (nanoseconds), so tests need not wait. */
    TimeBudgetLlmClient(LLMClient delegate, Duration budget, LongSupplier clock) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        if (budget.isZero() || budget.isNegative()) {
            throw new IllegalArgumentException("budget must be positive: " + budget);
        }
        this.budgetNanos = budget.toNanos();
        this.clock = Objects.requireNonNull(clock, "clock");
        this.inputStart = clock.getAsLong();
    }

    /** Starts the budget of the next input. */
    void startInput() {
        inputStart = clock.getAsLong();
        exhausted = false;
    }

    /** Whether the budget of the current input ran out while the game still wanted the model. */
    boolean budgetExhausted() {
        return exhausted;
    }

    /** The configured budget per input. */
    Duration budget() {
        return Duration.ofNanos(budgetNanos);
    }

    private long remainingNanos() {
        return budgetNanos - (clock.getAsLong() - inputStart);
    }

    /** Unavailable once the budget has run out (and whenever the wrapped client is). */
    @Override
    public boolean isAvailable() {
        if (remainingNanos() <= 0) {
            exhausted = true;
            return false;
        }
        return delegate.isAvailable();
    }

    @Override
    public String providerName() {
        return delegate.providerName();
    }

    /** Asks the wrapped client, but answers as failed when the budget runs out first. Never throws. */
    @Override
    public LlmResponse complete(LlmRequest request) {
        Objects.requireNonNull(request, "request");
        long remaining = remainingNanos();
        if (remaining <= 0) {
            exhausted = true;
            return new LlmResponse(null, false, BUDGET_USED_UP);
        }
        Future<LlmResponse> call = worker.submit(() -> delegate.complete(request));
        try {
            return call.get(remaining, TimeUnit.NANOSECONDS);
        } catch (TimeoutException late) {
            call.cancel(true);
            exhausted = true;
            return new LlmResponse(null, false, BUDGET_USED_UP);
        } catch (ExecutionException failed) {
            return new LlmResponse(null, false, "client error (" + failed.getCause().getClass().getSimpleName() + ")");
        } catch (InterruptedException interrupted) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            return new LlmResponse(null, false, "interrupted");
        }
    }

    /** Stops the worker threads (a call still running is interrupted). */
    @Override
    public void close() {
        worker.shutdownNow();
    }
}
