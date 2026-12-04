package engine.commands;

import engine.character.CharacterClass;
import engine.core.DiceRoller;
import engine.core.RulesEngine;
import engine.events.GameEventBus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The argument contract of the commands whose own tests do not check it: DROP, PUT, EQUIP, USE and TALK refuse
 * a null target (NullPointerException) and a blank one (IllegalArgumentException) when they are built; an
 * unknown target fails validate() with a reason and changes nothing; and execute() without a successful
 * validate() is refused (IllegalStateException) without changing the game. TAKE, MOVE and ATTACK already have
 * these checks in their own tests.
 *
 * <p>The rogue starts in the Village Square with a dagger and a pouch holding a healing potion.
 */
class CommandArgumentsTest {

    private final CommandTestGame game = new CommandTestGame(CharacterClass.ROGUE, "village-square");
    private final RulesEngine rules = new RulesEngine(new DiceRoller(0), new GameEventBus());

    private static void assertRefusesNullAndBlank(Function<String, GameCommand> build) {
        assertThrows(NullPointerException.class, () -> build.apply(null));
        for (String blank : new String[] {"", " ", "\t", " \n "}) {
            assertThrows(IllegalArgumentException.class, () -> build.apply(blank), "blank target \"" + blank + "\"");
        }
    }

    @Test
    void dropEquipUseAndTalkRefuseANullOrBlankTarget() {
        assertRefusesNullAndBlank(DropCommand::new);
        assertRefusesNullAndBlank(EquipCommand::new);
        assertRefusesNullAndBlank(UseItemCommand::new);
        assertRefusesNullAndBlank(TalkCommand::new);
    }

    @Test
    void putRefusesANullOrBlankItemOrContainer() {
        assertRefusesNullAndBlank(item -> new PutCommand(item, "pouch"));
        assertRefusesNullAndBlank(container -> new PutCommand("dagger", container));
    }

    @Test
    void targetsAreTrimmed() {
        assertTrue(new DropCommand("  dagger ").validate(game.state).isValid());
        assertTrue(new PutCommand(" dagger", "pouch  ").validate(game.state).isValid());
    }

    /** validate() of an unknown target is invalid, names the target and changes nothing. */
    @ParameterizedTest
    @ValueSource(strings = {"drop", "equip", "use", "talk", "put-item", "put-container"})
    void anUnknownTargetIsInvalidAndValidateChangesNothing(String which) {
        GameCommand command = switch (which) {
            case "drop" -> new DropCommand("ghost lantern");
            case "equip" -> new EquipCommand("ghost lantern");
            case "use" -> new UseItemCommand("ghost lantern");
            case "talk" -> new TalkCommand("ghost lantern");
            case "put-item" -> new PutCommand("ghost lantern", "pouch");
            case "put-container" -> new PutCommand("dagger", "ghost lantern");
            default -> throw new IllegalArgumentException(which);
        };
        String before = StateFingerprint.of(game.state);

        ValidationResult result = command.validate(game.state);

        assertFalse(result.isValid());
        assertTrue(result.getReason() != null && result.getReason().contains("ghost lantern"), result.getReason());
        assertEquals(before, StateFingerprint.of(game.state));
    }

    /** Through the rules engine an unknown target is a normal rejection: the reason, a REJECTED event, no change. */
    @Test
    void anUnknownTargetIsRejectedByTheRulesEngineWithoutChange() {
        game.assertRejectedWithoutChange(new DropCommand("ghost lantern"), new DropCommand("ghost lantern")
                .validate(game.state).getReason());
        game.assertRejectedWithoutChange(new TalkCommand("ghost lantern"), new TalkCommand("ghost lantern")
                .validate(game.state).getReason());
    }

    @ParameterizedTest
    @ValueSource(strings = {"drop", "equip", "use", "talk", "put-item", "put-container", "leave"})
    void executeWithoutASuccessfulValidateIsRefusedAndChangesNothing(String which) {
        GameCommand command = switch (which) {
            case "drop" -> new DropCommand("ghost lantern");
            case "equip" -> new EquipCommand("ghost lantern");
            case "use" -> new UseItemCommand("ghost lantern");
            case "talk" -> new TalkCommand("ghost lantern");
            case "put-item" -> new PutCommand("ghost lantern", "pouch");
            case "put-container" -> new PutCommand("dagger", "ghost lantern");
            case "leave" -> new LeaveCommand();   // not in a conversation
            default -> throw new IllegalArgumentException(which);
        };
        String before = StateFingerprint.of(game.state);

        assertThrows(IllegalStateException.class, () -> command.execute(game.state, rules));
        assertEquals(before, StateFingerprint.of(game.state));
    }
}
