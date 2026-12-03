package engine.core;

import engine.commands.ActionProposal;
import engine.commands.ActionResult;
import engine.commands.GameCommand;

/**
 * Is told about every command the {@link RulesEngine} processes, whether the engine carries it out or
 * rejects it (the mode does not allow it, or {@code validate()} fails). The KUMA evaluation session uses it
 * to record one tool observation per command; the game itself needs no observer ({@link #NONE}).
 *
 * <p>For each command, {@link #commandStarted} is called before the engine looks at it and
 * {@link #commandFinished} after its result is known (with the REJECTED event already attached) but before
 * the result's events are published, so work that an event triggers (e.g. the story memory's summary) is
 * not counted as part of the command. The proposal is the one the command was built from, or {@code null}
 * if the caller did not pass one.
 *
 * <p>Pattern role: <b>Observer</b> (the engine is the subject); it only observes and must not change the game.
 */
public interface CommandObserver {

    /** The observer that does nothing. */
    CommandObserver NONE = new CommandObserver() {
        @Override
        public void commandStarted(ActionProposal proposal, GameCommand command) {
        }

        @Override
        public void commandFinished(ActionProposal proposal, GameCommand command, ActionResult result) {
        }
    };

    void commandStarted(ActionProposal proposal, GameCommand command);

    void commandFinished(ActionProposal proposal, GameCommand command, ActionResult result);
}
