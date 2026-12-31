package tools.anta.photos.add;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Opens the real window and presses its buttons. */
@EnabledOnOs(OS.WINDOWS)
class WindowsFolderPickerTest {
    private static final int OK = 1;
    private static final int CANCEL = 2;
    private static final int NAME_FIELD = 0x480;
    private static final int GWL_ID = -12;
    private static final int WM_COMMAND = 0x0111;
    private static final int WM_SETTEXT = 0x000C;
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
            Memory text = new Memory((typed.length() + 1L) * 2);
            text.setWideString(0, typed);
            User32.INSTANCE.SendMessage(control(window, NAME_FIELD), WM_SETTEXT, new WPARAM(0),
                    new LPARAM(Pointer.nativeValue(text)));
        }
        // The first press may only go to the folder, and the second then selects it.
        for (int i = 0; i < 10; i++) {
            User32.INSTANCE.PostMessage(window, WM_COMMAND, new WPARAM(button),
                    new LPARAM(Pointer.nativeValue(control(window, button).getPointer())));
            try {
                return picked.get(2, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                // press again
            }
        }
        return fail("The window stayed open. It holds:\n" + String.join("\n", controls(window)));
    }

    private static HWND control(HWND window, int id) {
        HWND[] found = {null};
        User32.INSTANCE.EnumChildWindows(window, (child, data) -> {
            if (User32.INSTANCE.GetWindowLong(child, GWL_ID) == id && User32.INSTANCE.IsWindowVisible(child)) {
                found[0] = child;
            }
            return found[0] == null;
        }, null);
        assertNotNull(found[0], () -> "No control " + id + " in:\n" + String.join("\n", controls(window)));
        return found[0];
    }

    /** Describes everything in the window, to tell from a log what went wrong. */
    private static List<String> controls(HWND window) {
        List<String> all = new ArrayList<>();
        User32.INSTANCE.EnumChildWindows(window, (child, data) -> {
            char[] type = new char[64];
            int length = User32.INSTANCE.GetClassName(child, type, type.length);
            char[] text = new char[260];
            int written = User32.INSTANCE.GetWindowText(child, text, text.length);
            all.add("%d %s '%s' visible=%s style=%x".formatted(User32.INSTANCE.GetWindowLong(child, GWL_ID),
                    new String(type, 0, length), new String(text, 0, written), User32.INSTANCE.IsWindowVisible(child),
                    User32.INSTANCE.GetWindowLong(child, WinUser.GWL_STYLE)));
            return true;
        }, null);
        return all;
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
