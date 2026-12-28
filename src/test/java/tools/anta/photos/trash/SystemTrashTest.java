package tools.anta.photos.trash;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@EnabledOnOs(OS.WINDOWS)
class SystemTrashTest {
    @TempDir
    Path folder;

    @Test
    void movesToTheRecycleBin() throws IOException {
        Path file = Files.writeString(folder.toRealPath().resolve("snapshot è.txt"), "hello");
        new SystemTrash().accept(file);
        assertFalse(Files.exists(file));
    }

    @Test
    void refusesPathsWindowsWouldDeleteForGood() throws IOException {
        Path deep = folder.toRealPath();
        while (deep.toString().length() < 260) {
            deep = deep.resolve("a".repeat(60));
        }
        Files.createDirectories(deep);
        Path file = Files.writeString(deep.resolve("a.txt"), "hello");
        assertThrows(IOException.class, () -> new SystemTrash().accept(file));
        assertTrue(Files.exists(file));
    }
}
