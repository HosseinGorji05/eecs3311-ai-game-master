package engine.commands;

import engine.character.CharacterClass;
import engine.items.Container;
import engine.items.Inventory;
import engine.items.KeyItem;
import engine.world.Location;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The 10 kg carrying limit at its boundary when the weight sits two containers deep, through the TAKE and PUT
 * commands (the Inventory unit tests check the flat case). The rogue carries 1.7 kg: a dagger (1 kg) and a
 * pouch (0.2 kg) holding a healing potion (0.5 kg).
 */
class NestedWeightLimitTest {

    private final CommandTestGame game = new CommandTestGame(CharacterClass.ROGUE, "village-square");
    private final Inventory inventory = game.ari.getInventory();
    private final Location square = game.state.currentLocation();

    /** A crate (0.3 kg) holding a sack (0.5 kg) holding an anvil: 0.8 kg plus the anvil in all. */
    private Container crateWithAnvil(double anvilKg) {
        Container sack = new Container("sack", 0.5, 2);
        assertTrue(sack.add(new KeyItem("anvil", anvilKg)));
        Container crate = new Container("crate", 0.3, 2);
        assertTrue(crate.add(sack));
        return crate;
    }

    @Test
    void takingANestedLoadThatReachesExactlyTenKilogramsIsAllowed() {
        square.addItem(crateWithAnvil(7.5));   // 1.7 + 0.3 + 0.5 + 7.5 = 10.0

        ActionResult result = game.run(new TakeCommand("crate"));

        assertTrue(result.isSuccess(), result.getMessage());
        assertEquals(10.0, inventory.totalWeight(), 1e-9);
        assertEquals("anvil", inventory.find("anvil").getName(), "the anvil is reachable two containers deep");
    }

    @Test
    void takingANestedLoadThatReachesTenPointOneKilogramsIsRejectedWithoutChange() {
        Container crate = crateWithAnvil(7.6);   // 1.7 + 0.3 + 0.5 + 7.6 = 10.1
        square.addItem(crate);

        game.assertRejectedWithoutChange(new TakeCommand("crate"),
                "The crate is too heavy (8.4 kg). You carry 1.7 of 10 kg.");
        assertEquals(1.7, inventory.totalWeight(), 1e-9);
        assertTrue(square.getItems().contains(crate), "the crate stays where it was");
        assertNull(inventory.find("anvil"));
    }

    @Test
    void reorganisingALoadOfExactlyTenKilogramsIsStillAllowed() {
        square.addItem(crateWithAnvil(7.5));
        assertTrue(game.run(new TakeCommand("crate")).isSuccess());

        ActionResult intoTheCrate = game.run(new PutCommand("pouch", "crate"));
        ActionResult intoTheSack = game.run(new PutCommand("dagger", "sack"));

        assertTrue(intoTheCrate.isSuccess(), intoTheCrate.getMessage());
        assertTrue(intoTheSack.isSuccess(), intoTheSack.getMessage());
        assertEquals(10.0, inventory.totalWeight(), 1e-9, "moving items between containers keeps the weight");
    }

    @Test
    void atExactlyTenKilogramsOneMoreItemIsRejected() {
        square.addItem(crateWithAnvil(7.5));
        assertTrue(game.run(new TakeCommand("crate")).isSuccess());
        square.addItem(new KeyItem("feather", 0.1));

        ActionResult result = game.run(new TakeCommand("feather"));

        assertFalse(result.isSuccess());
        assertEquals(10.0, inventory.totalWeight(), 1e-9);
    }
}
