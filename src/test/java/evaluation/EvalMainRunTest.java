package evaluation;

import org.junit.jupiter.api.Test;
import presentation.EnvConfig;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Starting the evaluation session from the configuration: the provider's key must be set (no silent offline
 * play), unless the local-test flag allows it. Only in-memory configurations are used; no network or key.
 */
class EvalMainRunTest {

    private final ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

    private int run(String provider, Map<String, String> environment) {
        return EvalMain.run(provider, 1L, new EnvConfig(Map.of(), environment),
                new ByteArrayInputStream(new byte[0]),
                new PrintStream(outBytes, true, StandardCharsets.UTF_8),
                new PrintStream(errBytes, true, StandardCharsets.UTF_8));
    }

    private String err() {
        return errBytes.toString(StandardCharsets.UTF_8);
    }

    @Test
    void withoutADeepSeekKeyTheSessionExitsOneWithAMessageOnStandardError() {
        assertEquals(EvalMain.EXIT_FAILURE, run(null, Map.of()));

        assertTrue(err().contains("no API key for deepseek"), err());
        assertTrue(err().contains("DEEPSEEK_API_KEY"), err());
        assertTrue(err().contains(EvalMain.ALLOW_OFFLINE), err());
        assertEquals("", outBytes.toString(StandardCharsets.UTF_8));
    }

    @Test
    void withoutAGroqKeyTheSessionExitsOneToo() {
        assertEquals(EvalMain.EXIT_FAILURE, run("groq", Map.of()));
        assertTrue(err().contains("GROQ_API_KEY"), err());
    }

    @Test
    void thePlaceholderCountsAsNoKey() {
        assertEquals(EvalMain.EXIT_FAILURE, run(null, Map.of("DEEPSEEK_API_KEY", EnvConfig.PLACEHOLDER)));
    }

    @Test
    void theLocalTestFlagAllowsOfflinePlayWhenTheKeyIsMissing() {
        assertEquals(EvalMain.EXIT_OK, run(null, Map.of(EvalMain.ALLOW_OFFLINE, "1")));

        assertTrue(err().contains("plays offline (local tests only)"), err());
        assertTrue(err().contains("Evaluation session ready"), err());
    }

    @Test
    void theFlagMustBeExactlyOne() {
        assertEquals(EvalMain.EXIT_FAILURE, run(null, Map.of(EvalMain.ALLOW_OFFLINE, "true")));
    }

    @Test
    void anExplicitOfflineProviderWithoutTheFlagExitsOne() {
        assertEquals(EvalMain.EXIT_FAILURE, run(null, Map.of("LLM_PROVIDER", "offline")));
        assertTrue(err().contains("offline provider plays without a model"), err());
        assertTrue(err().contains(EvalMain.ALLOW_OFFLINE + "=1"), err());
        assertEquals("", outBytes.toString(StandardCharsets.UTF_8));

        errBytes.reset();
        assertEquals(EvalMain.EXIT_FAILURE, run("offline", Map.of()), "--llm offline needs the flag too");
        assertTrue(err().contains("offline provider plays without a model"), err());
    }

    @Test
    void anExplicitOfflineProviderWithTheFlagPlaysOffline() {
        assertEquals(EvalMain.EXIT_OK, run(null, Map.of("LLM_PROVIDER", "offline", EvalMain.ALLOW_OFFLINE, "1")));
        assertTrue(err().contains("plays offline (local tests only)"), err());
        assertTrue(err().contains("Evaluation session ready"), err());

        errBytes.reset();
        assertEquals(EvalMain.EXIT_OK, run("offline", Map.of(EvalMain.ALLOW_OFFLINE, "1")));
    }

    @Test
    void theFlagDoesNotMatterWhenTheKeyIsSet() {
        // A dummy value, never sent: the input is empty, so no model call is made.
        assertEquals(EvalMain.EXIT_OK, run(null, Map.of("DEEPSEEK_API_KEY", "dummy-not-a-key",
                EvalMain.ALLOW_OFFLINE, "1")));
        assertTrue(err().contains("Using the deepseek LLM provider"), err());
        assertFalse(err().contains("plays offline"), err());
    }

    @Test
    void anUnknownProviderExitsOne() {
        assertEquals(EvalMain.EXIT_FAILURE, run(null, Map.of("LLM_PROVIDER", "openai")));
        assertTrue(err().contains("unknown LLM provider"), err());
    }

    @Test
    void withAKeyTheSessionStartsAndNothingButJsonReachesStandardOutput() {
        // A dummy value, never sent: the input is empty, so no model call is made.
        assertEquals(EvalMain.EXIT_OK, run(null, Map.of("DEEPSEEK_API_KEY", "dummy-not-a-key")));

        assertEquals("", outBytes.toString(StandardCharsets.UTF_8));
        assertTrue(err().contains("Using the deepseek LLM provider"), "the provider notice goes to stderr: " + err());
        assertFalse(err().contains("dummy-not-a-key"), "the key is never printed");
    }
}
