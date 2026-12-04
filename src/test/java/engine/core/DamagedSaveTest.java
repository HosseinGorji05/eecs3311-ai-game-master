package engine.core;

import engine.character.CharacterClass;
import engine.character.CharacterFactory;
import engine.character.Stats;
import engine.persistence.GameSnapshot;
import engine.quests.Objective;
import engine.quests.ObjectiveType;
import engine.quests.Quest;
import engine.quests.QuestStatus;
import engine.quests.Reward;
import engine.world.World;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Restoring a save file that was damaged or edited by hand (F10): every rule StateJson checks is broken once,
 * by changing one piece of a real save. Each must be refused with "The saved game is damaged (...)" in words
 * a player can read, and the running game must stay exactly as it was. The last tests check that finished
 * quests (completed and failed) come back with their status, which no other test saves.
 *
 * <p>Ari the mage (staff 2 kg, two healing potions) in the Village Square, with one active side quest.
 */
class DamagedSaveTest {

    private GameState state;

    @BeforeEach
    void startGame() {
        state = new GameState();
        state.start(CharacterFactory.forClass(CharacterClass.MAGE).createCharacter("Ari", new Stats(2, 3, 5)),
                World.createDefault());
        state.getQuestLog().accept(sideQuest("bread-run", "bread"));
    }

    private static Quest sideQuest(String id, String item) {
        return new Quest(id, "Fetch the " + item, "Marta wants the " + item + ".", "tavern-keeper", false,
                List.of(new Objective(ObjectiveType.FETCH, item, 1)), new Reward(5, 10, null));
    }

    private static Quest quest(GameState game, String id) {
        return game.getQuestLog().allQuests().stream().filter(q -> q.getId().equals(id)).findFirst().orElseThrow();
    }

    /** The snapshot with the first {@code from} in its file replaced by {@code to}. */
    private GameSnapshot edited(String from, String to) throws IOException {
        String json = state.createSnapshot().toJson();
        int at = json.indexOf(from);
        assertTrue(at >= 0, "the save contains " + from);
        return GameSnapshot.fromJson(json.substring(0, at) + to + json.substring(at + from.length()));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "turn below 1                 | `\"turn\": 1,`                   | `\"turn\": 0,`",
        "turn missing                 | `\"turn\": 1,`                   | ``",
        "turn is text                 | `\"turn\": 1,`                   | `\"turn\": \"one\",`",
        "unknown mode                 | `\"kind\": \"exploration\"`      | `\"kind\": \"combat\"`",
        "talking to someone not here  | `\"kind\": \"exploration\"`      | `\"kind\": \"dialogue\", \"npc\": \"tavern-keeper\", \"questOffered\": false`",
        "current location unknown     | `\"currentLocation\": \"village-square\"` | `\"currentLocation\": \"castle\"`",
        "player HP above maximum      | `\"hp\": 18,`                    | `\"hp\": 19,`",
        "unknown class                | `\"class\": \"MAGE\"`            | `\"class\": \"BARD\"`",
        "stats break the point rules  | `\"strength\": 2,`               | `\"strength\": 8,`",
        "name is a number             | `\"name\": \"Ari\",`             | `\"name\": 7,`",
        "gold is text                 | `\"gold\": 0,`                   | `\"gold\": \"lots\",`",
        "xp not whole                 | `\"xp\": 0,`                     | `\"xp\": 2.5,`",
        "xp beyond int                | `\"xp\": 0,`                     | `\"xp\": 1e12,`",
        "equipped item not carried    | `\"xp\": 0,`                     | `\"xp\": 0, \"equipped\": 5,`",
        "equipped item no weapon      | `\"xp\": 0,`                     | `\"xp\": 0, \"equipped\": 1,`",
        "inventory over 10 kg         | `\"weight\": 2.0,`               | `\"weight\": 9.5,`",
        "item weight missing          | `\"weight\": 2.0,`               | ``",
        "item weight is text          | `\"weight\": 2.0,`               | `\"weight\": \"heavy\",`",
        "item weight is a list        | `\"weight\": 2.0,`               | `\"weight\": [],`",
        "equipped index is text       | `\"xp\": 0,`                     | `\"xp\": 0, \"equipped\": \"staff\",`",
        "visited is not a boolean     | `\"visited\": true,`             | `\"visited\": \"yes\",`",
        "two locations with one id    | `\"id\": \"tavern\",`            | `\"id\": \"village-square\",`",
        "exit to unknown location     | `\"to\": \"tavern\"`             | `\"to\": \"castle\"`",
        "start not in the world       | `\"start\": \"village-square\"`  | `\"start\": \"castle\"`",
        "unknown direction            | `\"direction\": \"NORTH\"`       | `\"direction\": \"UP\"`",
        "enemy HP above maximum       | `\"hp\": 8,`                     | `\"hp\": 9,`",
        "enemy HP zero                | `\"hp\": 8,`                     | `\"hp\": 0,`",
        "objective progress too high  | `\"progress\": 0`                | `\"progress\": 2`",
        "objective progress negative  | `\"progress\": 0`                | `\"progress\": -1`",
        "unknown quest status         | `\"status\": \"ACTIVE\"`         | `\"status\": \"LOST\"`",
        "unknown objective type       | `\"type\": \"FETCH\"`            | `\"type\": \"STEAL\"`",
        "quest log not a list         | `\"quests\": [`                  | `\"quests\": 3, \"x\": [`",
    })
    void aDamagedSaveIsRefusedInPlainWordsAndChangesNothing(String rule, String from, String to) throws IOException {
        GameSnapshot damaged = edited(from, to);
        String before = state.createSnapshot().getStateJson();

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> state.restore(damaged));

        String message = refused.getMessage();
        assertTrue(message.startsWith("The saved game is damaged ("), rule + ": " + message);
        assertFalse(message.contains("Cannot invoke") || message.contains("com.google") || message.contains("(null)")
                        || message.contains("No enum constant") || message.contains("For input string"),
                rule + ": the reason is shown to the player, so it must not be a Java internal: " + message);
        assertEquals(before, state.createSnapshot().getStateJson(), rule + ": the running game is unchanged");
    }

    /** The fields that used to be read without the checked helpers name the problem (defect fixed in Stage 3). */
    @ParameterizedTest(name = "{2}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "`\"weight\": 2.0,`         | ``                                 | missing weight",
        "`\"weight\": 2.0,`         | `\"weight\": \"heavy\",`           | weight is not a number",
        "`\"xp\": 0,`               | `\"xp\": 0, \"equipped\": \"staff\",` | equipped is not a number",
        "`\"class\": \"MAGE\"`      | `\"class\": \"BARD\"`              | unknown class BARD",
        "`\"direction\": \"NORTH\"` | `\"direction\": \"UP\"`            | unknown direction UP",
        "`\"status\": \"ACTIVE\"`   | `\"status\": \"LOST\"`             | unknown status LOST",
        "`\"type\": \"FETCH\"`      | `\"type\": \"STEAL\"`              | unknown type STEAL",
    })
    void theReasonNamesTheDamagedField(String from, String to, String reason) throws IOException {
        GameSnapshot damaged = edited(from, to);

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> state.restore(damaged));

        assertEquals("The saved game is damaged (" + reason + ").", refused.getMessage());
    }

    @Test
    void completedAndFailedQuestsComeBackWithTheirStatusAndProgress() throws IOException {
        Quest completed = sideQuest("herb-run", "healing herbs");
        state.getQuestLog().accept(completed);
        completed.getObjectives().get(0).advance();
        completed.complete();
        Quest failed = sideQuest("key-run", "shed key");
        state.getQuestLog().accept(failed);
        failed.fail();
        GameSnapshot saved = GameSnapshot.fromJson(state.createSnapshot().toJson());

        GameState loaded = new GameState();
        loaded.restore(saved);

        assertEquals(QuestStatus.ACTIVE, quest(loaded, "bread-run").getStatus());
        assertEquals(QuestStatus.COMPLETED, quest(loaded, "herb-run").getStatus());
        assertEquals(1, quest(loaded, "herb-run").getObjectives().get(0).getProgress());
        assertEquals(QuestStatus.FAILED, quest(loaded, "key-run").getStatus());
        assertEquals(state.createSnapshot().getStateJson(), loaded.createSnapshot().getStateJson());
    }

    @Test
    void aFailedQuestNoLongerCountsAsActiveAfterLoading() throws IOException {
        Quest failed = sideQuest("key-run", "shed key");
        state.getQuestLog().accept(failed);
        failed.fail();

        GameState loaded = new GameState();
        loaded.restore(GameSnapshot.fromJson(state.createSnapshot().toJson()));

        assertEquals(List.of("bread-run"), loaded.getQuestLog().activeQuests().stream().map(Quest::getId).toList());
    }
}
