package tools.anta.photos.add;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Opens the system's own window for selecting folders. A web page is never told where a folder is, but this app runs on
 * the same computer and can ask.
 */
@Component
public class FolderPicker {
    static final String TITLE = "Select folders with pictures";

    /** Thrown where there is no such window, for example on a server without a screen. */
    public static class Unavailable extends IOException {
        Unavailable(Throwable cause) {
            super("Folders can't be selected on this system", cause);
        }
    }

    /** Waits for the user. Returns nothing if they cancel. */
    public List<Path> pick() throws IOException, InterruptedException {
        String system = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (system.startsWith("windows")) {
            return WindowsFolderPicker.pick(TITLE);
        }
        if (system.contains("mac")) {
            return run(List.of("osascript", "-e", "set out to \"\"",
                    "-e", "repeat with f in (choose folder with prompt \"" + TITLE + "\" with multiple selections allowed)",
                    "-e", "set out to out & POSIX path of f & linefeed", "-e", "end repeat", "-e", "out"));
        }
        try {
            return run(List.of("zenity", "--file-selection", "--directory", "--multiple", "--separator=\n", "--title=" + TITLE));
        } catch (Unavailable e) {
            return run(List.of("kdialog", "--title", TITLE, "--getexistingdirectory", System.getProperty("user.home")));
        }
    }

    private static List<Path> run(List<String> command) throws IOException, InterruptedException {
        Process process;
        try {
            process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            throw new Unavailable(e);
        }
        try {
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int code = process.waitFor();
            if (code > 1) { // 1 means cancelled
                throw new Unavailable(null);
            }
            List<Path> folders = new ArrayList<>();
            output.lines().filter(line -> !line.isBlank()).forEach(line -> folders.add(Path.of(line)));
            return code == 0 ? folders : List.of();
        } finally {
            process.destroy();
        }
    }
}
