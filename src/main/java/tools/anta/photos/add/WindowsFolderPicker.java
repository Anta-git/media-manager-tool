package tools.anta.photos.add;

import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.COM.COMUtils;
import com.sun.jna.platform.win32.COM.Unknown;
import com.sun.jna.platform.win32.Guid.CLSID;
import com.sun.jna.platform.win32.Guid.IID;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WTypes;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinNT.HRESULT;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** The folder window of Windows Explorer, which JNA has no ready-made class for. */
final class WindowsFolderPicker {
    private static final CLSID FILE_OPEN_DIALOG = new CLSID("DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7");
    private static final IID IFILE_OPEN_DIALOG = new IID("D57C7288-D4AD-4768-BE02-9D969532D960");
    /** Folders only, that exist as files on disk, and more than one. */
    private static final int OPTIONS = 0x20 | 0x40 | 0x800 | 0x200;
    static final int WS_EX_TOPMOST = 0x8;
    private static final int CANCELLED = 0x800704C7;
    private static final int FILE_SYSTEM_PATH = 0x80058000;

    private WindowsFolderPicker() {
    }

    /** Calls a COM object's methods by their place in its interface, as listed in Windows' shobjidl_core.h. */
    private static final class ComObject extends Unknown implements AutoCloseable {
        ComObject(PointerByReference reference) {
            super(reference.getValue());
        }

        int call(int method, Object... arguments) {
            Object[] all = new Object[arguments.length + 1];
            all[0] = getPointer();
            System.arraycopy(arguments, 0, all, 1, arguments.length);
            return _invokeNativeInt(method, all);
        }

        /** Calls a method whose last argument receives another object. */
        ComObject get(int method, Object... arguments) {
            PointerByReference result = new PointerByReference();
            Object[] all = Arrays.copyOf(arguments, arguments.length + 1);
            all[arguments.length] = result;
            check(call(method, all));
            return new ComObject(result);
        }

        @Override
        public void close() {
            Release();
        }
    }

    private static void check(int result) {
        COMUtils.checkRC(new HRESULT(result));
    }

    static List<Path> pick(String title) throws IOException, InterruptedException {
        // Windows ties such a window to the thread that opened it, so it gets one to itself.
        FutureTask<List<Path>> task = new FutureTask<>(() -> show(title));
        Thread.ofPlatform().daemon().name("folder-picker").start(task);
        try {
            return task.get();
        } catch (ExecutionException e) {
            throw new FolderPicker.Unavailable(e.getCause());
        }
    }

    private static List<Path> show(String title) {
        check(Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_APARTMENTTHREADED).intValue());
        // Windows opens windows of background programs behind the browser, except above an owner that is always on top.
        HWND owner = User32.INSTANCE.CreateWindowEx(WS_EX_TOPMOST, "STATIC", title, WinUser.WS_POPUP,
                User32.INSTANCE.GetSystemMetrics(WinUser.SM_CXSCREEN) / 2, User32.INSTANCE.GetSystemMetrics(WinUser.SM_CYSCREEN) / 2,
                0, 0, null, null, null, null);
        try {
            PointerByReference created = new PointerByReference();
            check(Ole32.INSTANCE.CoCreateInstance(FILE_OPEN_DIALOG, null, WTypes.CLSCTX_INPROC_SERVER, IFILE_OPEN_DIALOG,
                    created).intValue());
            try (ComObject dialog = new ComObject(created)) {
                check(dialog.call(9, OPTIONS)); // SetOptions
                check(dialog.call(17, new WString(title))); // SetTitle
                int shown = dialog.call(3, owner); // Show
                if (shown == CANCELLED) {
                    return List.of();
                }
                check(shown);
                try (ComObject results = dialog.get(27)) { // GetResults
                    return paths(results);
                }
            }
        } finally {
            User32.INSTANCE.DestroyWindow(owner);
            Ole32.INSTANCE.CoUninitialize();
        }
    }

    private static List<Path> paths(ComObject results) {
        IntByReference count = new IntByReference();
        check(results.call(7, count)); // GetCount
        List<Path> paths = new ArrayList<>();
        for (int i = 0; i < count.getValue(); i++) {
            try (ComObject item = results.get(8, i)) { // GetItemAt
                PointerByReference name = new PointerByReference();
                check(item.call(5, FILE_SYSTEM_PATH, name)); // GetDisplayName
                Pointer text = name.getValue();
                paths.add(Path.of(text.getWideString(0)));
                Ole32.INSTANCE.CoTaskMemFree(text);
            }
        }
        return paths;
    }
}
