package tools.anta.photos.add;

import com.sun.jna.platform.win32.KnownFolders;
import com.sun.jna.platform.win32.Shell32Util;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;
import tools.anta.photos.PhotosProperties;
import tools.anta.photos.library.FolderScan;

/**
 * Keeps the pictures that were dropped on the page. The browser hands over their contents but not where they are, so
 * they are copied to a folder of their own.
 */
@Component
public class AddedPictures {
    private final Path folder;

    AddedPictures(PhotosProperties properties) {
        folder = (properties.addedDir() == null || properties.addedDir().toString().isEmpty()
                ? systemPictures().resolve("Media Manager") : properties.addedDir()).toAbsolutePath().normalize();
    }

    /** Windows can keep Pictures elsewhere, for example in OneDrive. */
    private static Path systemPictures() {
        if (System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")) {
            return Path.of(Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_Pictures));
        }
        return Path.of(System.getProperty("user.home"), "Pictures");
    }

    public Path folder() {
        return folder;
    }

    /**
     * Saves one picture.
     *
     * @param name     its name, with the dropped folders it was in, separated by slashes
     * @param modified when it was last changed, in milliseconds
     */
    public void save(String name, long modified, InputStream contents) throws IOException {
        Path target = folder.resolve(safe(name));
        Files.createDirectories(target.getParent());
        // Not a picture by name, so a scan at the wrong moment leaves it alone.
        Path part = Files.createTempFile(target.getParent(), "adding-", ".part");
        try {
            Files.copy(contents, part, StandardCopyOption.REPLACE_EXISTING);
            Files.setLastModifiedTime(part, FileTime.fromMillis(modified));
            synchronized (this) {
                Path free = target;
                for (int i = 2; Files.exists(free); i++) {
                    if (Files.mismatch(part, free) == -1) {
                        return; // it was added before
                    }
                    free = target.resolveSibling(numbered(target.getFileName().toString(), i));
                }
                Files.move(part, free);
            }
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static String numbered(String name, int number) {
        int dot = name.lastIndexOf('.');
        return name.substring(0, dot) + " (" + number + ")" + name.substring(dot);
    }

    /** Makes a name from the page into one that stays inside the folder and works on Windows. */
    static Path safe(String name) {
        List<String> parts = new ArrayList<>();
        for (String part : name.split("/")) {
            String clean = part.replaceAll("[\\\\:*?\"<>|\\p{Cntrl}]", "_").replaceAll("[. ]+$", "").strip();
            if (clean.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?")) {
                clean = "_" + clean;
            }
            if (!clean.isEmpty()) {
                parts.add(clean);
            }
        }
        if (parts.isEmpty() || !FolderScan.types().contains(FolderScan.extension(parts.getLast()))) {
            throw new IllegalArgumentException("Not a picture this app can read: " + name);
        }
        return Path.of(String.join("/", parts));
    }
}
