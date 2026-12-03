package engine.core;

import engine.character.CharacterClass;
import engine.character.CharacterFactory;
import engine.character.Stats;
import engine.commands.ActionProposal;
import engine.commands.ActionResult;
import engine.commands.ActionType;
import engine.commands.CommandFactory;
import engine.commands.GameCommand;
import engine.events.EventType;
import engine.events.GameEventBus;
import engine.world.World;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The {@link CommandObserver} hook of {@link RulesEngine#executeAll}: what it sees, and when. */
class RulesEngineObserverTest {

    private final GameEventBus bus = new GameEventBus();
    private final RulesEngine rules = new RulesEngine(new DiceRoller(0), bus);
    private final CommandFactory factory = new CommandFactory();
    private final List<String> log = new ArrayList<>();
    private GameState state;

    /** Records every call, with the proposal's target and the result. */
    private final CommandObserver recorder = new CommandObserver() {
        @Override
        public void commandStarted(ActionProposal proposal, GameCommand command) {
            log.add("start " + command.getType() + " " + (proposal == null ? "-" : proposal.getTarget()));
        }

        @Override
        public void commandFinished(ActionProposal proposal, GameCommand command, ActionResult result) {
            log.add("finish " + command.getType() + " " + result.isSuccess() + " events=" + result.getEvents().size());
        }
    };

    @BeforeEach
    void startGame() {
        state = new GameState();
        state.start(CharacterFactory.forClass(CharacterClass.WARRIOR).createCharacter("Aria", new Stats(5, 3, 2)),
                World.createDefault());
        bus.subscribe(event -> log.add("published " + event.getType()));
        rules.setCommandObserver(recorder);
    }

    @Test
    void eachCommandIsReportedWithItsProposalBeforeItsEventsArePublished() {
        ActionProposal move = new ActionProposal(ActionType.MOVE, "north", null);
        ActionProposal flee = new ActionProposal(ActionType.FLEE, null, null);

        List<ActionResult> results = rules.executeAll(List.of(move, flee),
                List.of(factory.create(move), factory.create(flee)), state);

        assertEquals(2, results.size());
        assertEquals(List.of(
                "start MOVE north", "finish MOVE true events=1", "published MOVEMENT",
                "start FLEE null", "finish FLEE false events=1", "published " + EventType.REJECTED), log);
    }

    @Test
    void aRejectedCommandIsReportedWithItsReason() {
        List<ActionResult> seen = new ArrayList<>();
        rules.setCommandObserver(new CommandObserver() {
            @Override
            public void commandStarted(ActionProposal proposal, GameCommand command) {
            }

            @Override
            public void commandFinished(ActionProposal proposal, GameCommand command, ActionResult result) {
                seen.add(result);
            }
        });
        ActionProposal leave = new ActionProposal(ActionType.LEAVE, null, null);

        ActionResult result = rules.executeAll(List.of(leave), List.of(factory.create(leave)), state).get(0);

        assertSame(result, seen.get(0));
        assertEquals("You are not talking to anyone.", seen.get(0).getMessage());
    }

    @Test
    void withoutProposalsTheObserverGetsNull() {
        rules.executeAll(List.of(factory.create(new ActionProposal(ActionType.LOOK, null, null))), state);

        assertEquals("start LOOK -", log.get(0));
    }

    @Test
    void proposalsMustMatchTheCommandsOneToOne() {
        ActionProposal look = new ActionProposal(ActionType.LOOK, null, null);

        assertThrows(IllegalArgumentException.class,
                () -> rules.executeAll(List.of(look, look), List.of(factory.create(look)), state));
        assertEquals(1, state.getTurn(), "nothing ran");
    }

    @Test
    void theDefaultObserverDoesNothing() {
        RulesEngine plain = new RulesEngine(new DiceRoller(0), new GameEventBus());
        ActionProposal look = new ActionProposal(ActionType.LOOK, null, null);

        assertEquals(1, plain.executeAll(List.of(look), List.of(factory.create(look)), state).size());
        assertThrows(NullPointerException.class, () -> plain.setCommandObserver(null));
    }
}
