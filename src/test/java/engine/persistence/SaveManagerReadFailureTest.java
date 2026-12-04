package engine.persistence;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A save slot whose file exists but cannot be read (F10 error handling): loading reports "could not be read"
 * with the reason, and listing the slots leaves it out instead of failing. SaveManagerTest covers missing and
 * damaged files.
 */
class SaveManagerReadFailureTest {

    @TempDir
    Path directory;

    private final GameSnapshot snapshot = new GameSnapshot("{\"turn\":1}", "Ari", "Tavern");

    @Test
    void aSlotThatIsADirectoryCannotBeReadAndIsNotListed() throws IOException {
        SaveManager saves = new SaveManager(directory);
        saves.save("good", snapshot);
        Files.createDirectory(directory.resolve("broken.json"));

        IOException failure = assertThrows(IOException.class, () -> saves.load("broken"));

        assertTrue(failure.getMessage().startsWith("The save file could not be read ("), failure.getMessage());
        assertEquals(List.of("good"), saves.listSlots().stream().map(SaveSlotInfo::getSlot).toList());
    }

    @Test
    void aSaveWithoutReadPermissionIsReportedAsAccessDeniedAndIsNotListed() throws IOException {
        SaveManager saves = new SaveManager(directory);
        saves.save("good", snapshot);
        saves.save("locked", snapshot);
        Path locked = directory.resolve("locked.json");
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("-w-------"));
        try {
            assumeTrue(!Files.isReadable(locked), "the file system lets this user read it anyway (e.g. root)");

            IOException failure = assertThrows(IOException.class, () -> saves.load("locked"));

            assertEquals("The save file could not be read (access denied: " + locked + ").", failure.getMessage());
            assertEquals(List.of("good"), saves.listSlots().stream().map(SaveSlotInfo::getSlot).toList());
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rw-------"));
        }
    }
}
