package evaluation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import engine.core.DiceRoller;
import engine.persistence.SaveManager;
import llm.ScriptedLLMClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration through the KUMA evaluation entry point with a scripted model instead of the fallback parser:
 * free-text inputs go through the real interpreter and narrator (EvalMain -> CliGameView -> GameController ->
 * ActionInterpreter -> CommandFactory -> RulesEngine -> Narrator), and the game state carries from one input
 * to the next. The shed is locked at first; the key taken in the Tavern two inputs later opens it. No network,
 * key or .env is used.
 *
 * <p>Each free-text input costs exactly two model calls (interpret, then narrate); the fixed word "journal"
 * costs none. The test checks that every scripted reply is used, so no turn fell back to the keyword parser.
 */
class EvalScriptedModelSessionTest {

    @TempDir
    Path saves;

    private static String actions(String type, String target) {
        return "{\"actions\":[{\"type\":\"" + type + "\",\"target\":\"" + target + "\"}]}";
    }

    private static String narration(String text) {
        return "{\"narration\":\"" + text + "\"}";
    }

    private static final String LOCKED = "Aria leans on the shed door. It does not give an inch.";
    private static final String TAVERN = "Aria steps into the warm tavern. Marta nods from behind the bar.";
    private static final String KEY = "Aria slips the small key into her belt. Nobody seems to mind.";
    private static final String SQUARE = "Aria walks back out into the square. The well creaks in the wind.";
    private static final String SHED = "The key turns with a dry click. Aria ducks into the cramped shed.";

    @Test
    void aScriptedModelPlaysSeveralInputsAndTheStateCarriesAcrossThem() {
        ScriptedLLMClient model = new ScriptedLLMClient(List.of(
                actions("move", "east"), narration(LOCKED),
                actions("move", "north"), narration(TAVERN),
                actions("take", "shed key"), narration(KEY),
                actions("move", "south"), narration(SQUARE),
                actions("move", "east"), narration(SHED)));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String stdin = EvalMainTest.requests("try the shed door to the east", "head up to the tavern",
                "pocket that key", "back to the square", "open the shed now", "journal");

        int exit = EvalMain.runSession(model, new DiceRoller(42), new SaveManager(saves), EvalMain.LLM_BUDGET,
                new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                (request, err) -> EvalTrace.withExporter(new RecordingExporter()));

        assertEquals(EvalMain.EXIT_OK, exit);
        List<JsonObject> answers = out.toString(StandardCharsets.UTF_8).lines()
                .map(line -> JsonParser.parseString(line).getAsJsonObject()).toList();
        assertEquals(List.of("1", "2", "3", "4", "5", "6"),
                answers.stream().map(answer -> answer.get("id").getAsString()).toList());
        List<String> outputs = answers.stream().map(answer -> answer.get("output").getAsString()).toList();

        assertTrue(outputs.get(0).contains("shed key"), "locked: the refusal names the missing key: " + outputs.get(0));
        assertFalse(outputs.get(0).contains("Tool Shed\n"), "the player did not get in: " + outputs.get(0));
        assertTrue(outputs.get(1).startsWith("Tavern"), outputs.get(1));
        assertTrue(outputs.get(2).toLowerCase().contains("shed key"), outputs.get(2));
        assertTrue(outputs.get(3).startsWith("Village Square"), outputs.get(3));
        assertTrue(outputs.get(4).startsWith("You unlock the way with the shed key.\nTool Shed\n"),
                "the key taken two inputs earlier opens the door and the player arrives: " + outputs.get(4));
        assertTrue(outputs.get(5).contains("Tool Shed"), "the story memory has the visit: " + outputs.get(5));

        List<String> narrations = List.of(LOCKED, TAVERN, KEY, SQUARE, SHED);
        for (int i = 0; i < narrations.size(); i++) {
            assertTrue(outputs.get(i).endsWith(narrations.get(i)), "the model's narration closes turn " + (i + 1)
                    + ": " + outputs.get(i));
            assertFalse(outputs.get(i).contains("Basic-command mode") || outputs.get(i).contains("pre-written"),
                    "no fallback in turn " + (i + 1) + ": " + outputs.get(i));
        }
        assertFalse(model.isAvailable(), "every scripted reply was used: two per free-text input, none for journal");
    }
}
