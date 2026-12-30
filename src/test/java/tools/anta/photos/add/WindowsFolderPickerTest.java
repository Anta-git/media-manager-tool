package tools.anta.photos.add;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Opens the real window and presses its buttons. */
@EnabledOnOs(OS.WINDOWS)
class WindowsFolderPickerTest {
    private static final int OK = 1;
    private static final int CANCEL = 2;
    @TempDir
    Path temp;

    private static List<Path> pick(String typed, int button) throws Exception {
        String title = "Folder picker test " + System.nanoTime();
        CompletableFuture<List<Path>> picked = CompletableFuture.supplyAsync(() -> {
            try {
                return WindowsFolderPicker.pick(title);
            } catch (IOException | InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        HWND window = null;
        for (int i = 0; i < 100 && window == null && !picked.isDone(); i++) {
            Thread.sleep(200);
            window = User32.INSTANCE.FindWindow("#32770", title);
        }
        if (picked.isDone()) {
            picked.get(); // shows why it closed
        }
        assertNotNull(window, "The window did not open");
        assertNotEquals(0, User32.INSTANCE.GetWindowLong(window, WinUser.GWL_EXSTYLE) & WindowsFolderPicker.WS_EX_TOPMOST,
                "The window would open behind the browser");
        Thread.sleep(1500); // it fills in its controls after appearing
        if (typed != null) {
            HWND[] edit = {null};
            User32.INSTANCE.EnumChildWindows(window, (child, data) -> {
                char[] name = new char[64];
                int length = User32.INSTANCE.GetClassName(child, name, name.length);
                if (new String(name, 0, length).equals("Edit") && User32.INSTANCE.IsWindowVisible(child)) {
                    edit[0] = child;
                    return false;
                }
                return true;
            }, null);
            assertNotNull(edit[0], "The window has no name field");
            for (char c : typed.toCharArray()) {
                User32.INSTANCE.PostMessage(edit[0], WinUser.WM_CHAR, new WPARAM(c), new LPARAM(0));
            }
            Thread.sleep(500);
        }
        User32.INSTANCE.PostMessage(window, 0x0111 /* WM_COMMAND */, new WPARAM(button), new LPARAM(0));
        return picked.get(20, TimeUnit.SECONDS);
    }

    @Test
    void returnsTheSelectedFolder() throws Exception {
        Path folder = Files.createDirectory(temp.toRealPath().resolve("Días de playa"));
        assertEquals(List.of(folder), pick(folder.toString(), OK));
    }

    @Test
    void returnsNothingWhenCancelled() throws Exception {
        assertEquals(List.of(), pick(null, CANCEL));
    }
}
