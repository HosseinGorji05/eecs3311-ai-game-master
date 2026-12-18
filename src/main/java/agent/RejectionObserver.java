package agent;

/**
 * Is told the exact reason each time an {@link LlmTask} rejects a reply that the model did give (the
 * category "invalid output": the reply could not be parsed, or it broke one of the task's rules, e.g. the
 * {@link Narrator}'s {@code HIT_MISS: it says "strike" but no attack hit}). It is not told about failed
 * calls that brought no reply (no client, HTTP errors, timeouts). The KUMA evaluation session uses it to put
 * the Narrator's reasons on the turn's span when trace diagnostics are on; the game needs none
 * ({@link #NONE}).
 *
 * <p>Pattern role: <b>Observer</b> (the task is the subject); it only observes and must not change the game.
 */
@FunctionalInterface
public interface RejectionObserver {

    /** The observer that does nothing. */
    RejectionObserver NONE = reason -> {
    };

    /**
     * One reply was rejected.
     *
     * @param reason the exact rule the reply broke, as the debug output prints it (never the request or a key)
     */
    void replyRejected(String reason);
}
