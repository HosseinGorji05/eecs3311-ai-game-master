package evaluation;

import llm.LLMClient;
import llm.LlmRequest;
import llm.LlmResponse;
import llm.ScriptedLLMClient;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The per-input model time budget of the evaluation session. */
class TimeBudgetLlmClientTest {

    private static final LlmRequest REQUEST = new LlmRequest("system", "user", false, 10);
    private static final long SECOND = 1_000_000_000L;

    private final AtomicLong now = new AtomicLong();

    private TimeBudgetLlmClient budgeted(LLMClient client, int seconds) {
        return new TimeBudgetLlmClient(client, Duration.ofSeconds(seconds), now::get);
    }

    @Test
    void withinTheBudgetCallsPassThrough() {
        try (TimeBudgetLlmClient client = budgeted(new ScriptedLLMClient(List.of("hello")), 90)) {
            assertTrue(client.isAvailable());
            LlmResponse response = client.complete(REQUEST);

            assertTrue(response.isOk());
            assertEquals("hello", response.getText());
            assertFalse(client.budgetExhausted());
            assertEquals("scripted", client.providerName());
        }
    }

    @Test
    void afterTheBudgetTheClientIsUnavailableAndNotCalled() {
        AtomicInteger calls = new AtomicInteger();
        LLMClient counting = new LLMClient() {
            @Override
            public LlmResponse complete(LlmRequest request) {
                calls.incrementAndGet();
                return new LlmResponse("x", true, null);
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public String providerName() {
                return "counting";
            }
        };
        try (TimeBudgetLlmClient client = budgeted(counting, 90)) {
            client.startInput();
            now.addAndGet(90 * SECOND);

            assertFalse(client.isAvailable());
            LlmResponse response = client.complete(REQUEST);

            assertFalse(response.isOk());
            assertEquals(TimeBudgetLlmClient.BUDGET_USED_UP, response.getError());
            assertEquals(0, calls.get());
            assertTrue(client.budgetExhausted());
        }
    }

    @Test
    void theNextInputStartsAFreshBudget() {
        try (TimeBudgetLlmClient client = budgeted(new ScriptedLLMClient(List.of("a", "b")), 90)) {
            client.startInput();
            now.addAndGet(100 * SECOND);
            assertFalse(client.isAvailable());

            client.startInput();

            assertTrue(client.isAvailable());
            assertFalse(client.budgetExhausted());
        }
    }

    @Test
    void aCallStillRunningWhenTheBudgetEndsIsCutOff() {
        LLMClient hanging = new LLMClient() {
            @Override
            public LlmResponse complete(LlmRequest request) {
                try {
                    Thread.sleep(10_000);
                    return new LlmResponse("late", true, null);
                } catch (InterruptedException interrupted) {
                    return new LlmResponse(null, false, "interrupted");
                }
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public String providerName() {
                return "hanging";
            }
        };
        try (TimeBudgetLlmClient client = new TimeBudgetLlmClient(hanging, Duration.ofMillis(100))) {
            client.startInput();
            long start = System.nanoTime();

            LlmResponse response = client.complete(REQUEST);

            assertTrue(System.nanoTime() - start < 5 * SECOND);
            assertFalse(response.isOk());
            assertEquals(TimeBudgetLlmClient.BUDGET_USED_UP, response.getError());
            assertTrue(client.budgetExhausted());
        }
    }

    @Test
    void anUnavailableClientStaysUnavailable() {
        try (TimeBudgetLlmClient client = budgeted(new ScriptedLLMClient(List.of()), 90)) {
            assertFalse(client.isAvailable());
            assertFalse(client.budgetExhausted(), "offline is not a used-up budget");
        }
    }

    @Test
    void aClientThatThrowsGivesAFailedResponse() {
        LLMClient throwing = new LLMClient() {
            @Override
            public LlmResponse complete(LlmRequest request) {
                throw new IllegalStateException("boom");
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public String providerName() {
                return "throwing";
            }
        };
        try (TimeBudgetLlmClient client = budgeted(throwing, 90)) {
            LlmResponse response = client.complete(REQUEST);

            assertFalse(response.isOk());
            assertEquals("client error (IllegalStateException)", response.getError());
        }
    }

    @Test
    void theBudgetMustBePositive() {
        assertThrows(IllegalArgumentException.class,
                () -> new TimeBudgetLlmClient(new ScriptedLLMClient(List.of()), Duration.ZERO));
    }
}
