package tools.anta.photos.trash;

import com.sun.jna.platform.FileUtils;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Shell32;
import com.sun.jna.platform.win32.ShellAPI;
import com.sun.jna.platform.win32.WinBase;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/** The Recycle Bin of whatever system this is. */
@Component
class SystemTrash implements Trash {
    /** Asks before deleting anything that does not fit in the Recycle Bin. */
    private static final int FOF_WANTNUKEWARNING = 0x4000;

    @Override
    public void accept(Path file) throws IOException {
        Path path = file.toAbsolutePath();
        String system = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (system.startsWith("windows")) {
            windows(path);
        } else if (system.contains("mac")) {
            FileUtils.getInstance().moveToTrash(new File[] {path.toFile()});
        } else {
            linux(path);
        }
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The system did not move it to the Recycle Bin");
        }
    }

    private static void windows(Path path) throws IOException {
        // Windows deletes for good, without a word, what these two checks catch.
        if (path.toString().length() > 259) {
            throw new IOException("The path is too long for the Recycle Bin");
        }
        if (Kernel32.INSTANCE.GetDriveType(path.getRoot().toString()) != WinBase.DRIVE_FIXED) {
            throw new IOException("This drive has no Recycle Bin");
        }
        ShellAPI.SHFILEOPSTRUCT operation = new ShellAPI.SHFILEOPSTRUCT();
        operation.wFunc = ShellAPI.FO_DELETE;
        operation.pFrom = operation.encodePaths(new String[] {path.toString()});
        operation.fFlags = (short) (ShellAPI.FOF_ALLOWUNDO | ShellAPI.FOF_NOCONFIRMATION | ShellAPI.FOF_SILENT
                | ShellAPI.FOF_NOERRORUI | FOF_WANTNUKEWARNING);
        int code = Shell32.INSTANCE.SHFileOperation(operation);
        if (code == 32) {
            throw new IOException("Another program is using this file");
        }
        if (code != 0 || operation.fAnyOperationsAborted) {
            throw new IOException("Windows could not recycle it (code " + code + ")");
        }
    }

    private static void linux(Path path) throws IOException {
        Process process = new ProcessBuilder("gio", "trash", "--", path.toString()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("This folder has no trash");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }
}
