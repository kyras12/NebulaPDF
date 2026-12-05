package nebulapdf;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.awt.Window;
import java.io.File;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.concurrent.atomic.AtomicReference;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;
import static java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/**
 * Talks to Windows directly using Java's Foreign Function API (Java 22+). Shows the modern
 * File Explorer "Open" and "Save as" windows (IFileOpenDialog / IFileSaveDialog) and colors
 * title bars with the Desktop Window Manager.
 */
final class WinNative implements NativeBridge.Impl {
    private static final Linker LINKER = Linker.nativeLinker();
    private static final Arena LIBS = Arena.global();
    private static final SymbolLookup OLE32 = SymbolLookup.libraryLookup("ole32", LIBS);
    private static final SymbolLookup SHELL32 = SymbolLookup.libraryLookup("shell32", LIBS);
    private static final SymbolLookup USER32 = SymbolLookup.libraryLookup("user32", LIBS);
    private static final SymbolLookup DWMAPI = SymbolLookup.libraryLookup("dwmapi", LIBS);

    private static final MethodHandle CO_INITIALIZE_EX = fn(OLE32, "CoInitializeEx", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
    private static final MethodHandle CO_UNINITIALIZE = fn(OLE32, "CoUninitialize", FunctionDescriptor.ofVoid());
    private static final MethodHandle CO_CREATE_INSTANCE = fn(OLE32, "CoCreateInstance",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
    private static final MethodHandle CO_TASK_MEM_FREE = fn(OLE32, "CoTaskMemFree", FunctionDescriptor.ofVoid(ADDRESS));
    private static final MethodHandle SH_CREATE_ITEM = fn(SHELL32, "SHCreateItemFromParsingName",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
    private static final MethodHandle FIND_WINDOW_EX = fn(USER32, "FindWindowExW", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
    private static final MethodHandle GET_WINDOW_PID = fn(USER32, "GetWindowThreadProcessId", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
    private static final MethodHandle GET_WINDOW_TEXT = fn(USER32, "GetWindowTextW", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT));
    private static final MethodHandle DWM_SET_ATTRIBUTE = fn(DWMAPI, "DwmSetWindowAttribute",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT));

    private static final String CLSID_FILE_OPEN = "DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7";
    private static final String CLSID_FILE_SAVE = "C0B4E2F3-BA21-4773-8DBA-335EC946EB8B";
    private static final String IID_FILE_OPEN = "D57C7288-D4AD-4768-BE02-9D969532D960";
    private static final String IID_FILE_SAVE = "84BCCD23-5FDE-4CDB-AEA4-AF64B83D78AB";
    private static final String IID_SHELL_ITEM = "43826D1E-E718-42EE-BC55-A1E261C37BFE";

    private static final int COINIT_APARTMENTTHREADED = 0x2, COINIT_DISABLE_OLE1DDE = 0x4, CLSCTX_INPROC_SERVER = 0x1;
    private static final int FOS_OVERWRITEPROMPT = 0x2, FOS_NOCHANGEDIR = 0x8, FOS_FORCEFILESYSTEM = 0x40,
            FOS_PATHMUSTEXIST = 0x800, FOS_FILEMUSTEXIST = 0x1000;
    private static final int SIGDN_FILESYSPATH = 0x80058000;
    private static final int HRESULT_CANCELLED = 0x800704C7;

    // Positions of the methods in the COM interfaces' function tables (from shobjidl.h).
    private static final int RELEASE = 2, SHOW = 3, SET_FILE_TYPES = 4, SET_FILE_TYPE_INDEX = 5, SET_OPTIONS = 9, GET_OPTIONS = 10,
            SET_FOLDER = 12, SET_FILE_NAME = 15, SET_TITLE = 17, GET_RESULT = 20, SET_DEFAULT_EXTENSION = 22;
    private static final int ITEM_GET_DISPLAY_NAME = 5;

    private static final FunctionDescriptor FD_NONE = FunctionDescriptor.of(JAVA_INT, ADDRESS);
    private static final FunctionDescriptor FD_PTR = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS);
    private static final FunctionDescriptor FD_INT = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT);
    private static final FunctionDescriptor FD_INT_PTR = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS);

    private static MethodHandle fn(SymbolLookup lib, String name, FunctionDescriptor fd) {
        return LINKER.downcallHandle(lib.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), fd);
    }

    // ------------------------------------------------------------------ file dialogs

    @Override
    public File openFile(Window owner, String title, String filterName, String[] extensions, File dir) throws Exception {
        long hwnd = hwndOf(owner, false);
        return onDialogThread(() -> show(false, hwnd, title, filterName, extensions, null, dir));
    }

    @Override
    public File saveFile(Window owner, String title, String filterName, String[] extensions, String fileName, File dir) throws Exception {
        long hwnd = hwndOf(owner, false);
        return onDialogThread(() -> show(true, hwnd, title, filterName, extensions, fileName, dir));
    }

    /**
     * File dialogs need a thread set up for COM. While the dialog is open, the Swing thread keeps
     * handling events (so the window still repaints) through a secondary event loop.
     */
    private static File onDialogThread(Job job) throws Exception {
        AtomicReference<File> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        Runnable body = () -> {
            try {
                result.set(job.run());
            } catch (Throwable t) {
                error.set(t);
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
            Thread t = new Thread(() -> {
                body.run();
                SwingUtilities.invokeLater(loop::exit);
            }, "file-dialog");
            t.setDaemon(true);
            t.start();
            loop.enter();
        } else {
            Thread t = new Thread(body, "file-dialog");
            t.setDaemon(true);
            t.start();
            t.join();
        }
        Throwable e = error.get();
        if (e instanceof Exception ex) throw ex;
        if (e != null) throw new Exception(e);
        return result.get();
    }

    private interface Job {
        File run() throws Throwable;
    }

    private static File show(boolean save, long owner, String title, String filterName, String[] extensions, String fileName, File dir)
            throws Throwable {
        int hr = (int) CO_INITIALIZE_EX.invokeExact(MemorySegment.NULL, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE);
        boolean initialized = hr >= 0;
        try (Arena a = Arena.ofConfined()) {
            MemorySegment out = a.allocate(ADDRESS);
            check((int) CO_CREATE_INSTANCE.invokeExact(guid(a, save ? CLSID_FILE_SAVE : CLSID_FILE_OPEN), MemorySegment.NULL,
                    CLSCTX_INPROC_SERVER, guid(a, save ? IID_FILE_SAVE : IID_FILE_OPEN), out), "CoCreateInstance");
            MemorySegment dialog = out.get(ADDRESS, 0);
            try {
                MemorySegment options = a.allocate(JAVA_INT);
                check(call(dialog, GET_OPTIONS, FD_PTR, options), "GetOptions");
                int flags = options.get(JAVA_INT, 0) | FOS_FORCEFILESYSTEM | FOS_NOCHANGEDIR | FOS_PATHMUSTEXIST
                        | (save ? FOS_OVERWRITEPROMPT : FOS_FILEMUSTEXIST);
                check(call(dialog, SET_OPTIONS, FD_INT, flags), "SetOptions");

                String pattern = "*." + String.join(";*.", extensions);
                MemorySegment spec = a.allocate(ADDRESS.byteSize() * 2);
                spec.set(ADDRESS, 0, a.allocateFrom(filterName + " (" + pattern.replace(";", ", ") + ")", UTF_16LE));
                spec.set(ADDRESS, ADDRESS.byteSize(), a.allocateFrom(pattern, UTF_16LE));
                check(call(dialog, SET_FILE_TYPES, FD_INT_PTR, 1, spec), "SetFileTypes");
                call(dialog, SET_FILE_TYPE_INDEX, FD_INT, 1);
                if (save) call(dialog, SET_DEFAULT_EXTENSION, FD_PTR, a.allocateFrom(extensions[0], UTF_16LE));
                if (title != null) call(dialog, SET_TITLE, FD_PTR, a.allocateFrom(title, UTF_16LE));
                if (fileName != null) call(dialog, SET_FILE_NAME, FD_PTR, a.allocateFrom(fileName, UTF_16LE));
                if (dir != null && dir.isDirectory()) {
                    MemorySegment itemOut = a.allocate(ADDRESS);
                    int r = (int) SH_CREATE_ITEM.invokeExact(a.allocateFrom(dir.getAbsolutePath(), UTF_16LE), MemorySegment.NULL,
                            guid(a, IID_SHELL_ITEM), itemOut);
                    if (r >= 0) {
                        MemorySegment folder = itemOut.get(ADDRESS, 0);
                        call(dialog, SET_FOLDER, FD_PTR, folder);
                        call(folder, RELEASE, FD_NONE);
                    }
                }

                hr = call(dialog, SHOW, FD_PTR, MemorySegment.ofAddress(owner));
                if (hr == HRESULT_CANCELLED) return null;
                check(hr, "Show");

                MemorySegment resultOut = a.allocate(ADDRESS);
                check(call(dialog, GET_RESULT, FD_PTR, resultOut), "GetResult");
                MemorySegment item = resultOut.get(ADDRESS, 0);
                try {
                    MemorySegment nameOut = a.allocate(ADDRESS);
                    check(call(item, ITEM_GET_DISPLAY_NAME, FD_INT_PTR, SIGDN_FILESYSPATH, nameOut), "GetDisplayName");
                    MemorySegment name = nameOut.get(ADDRESS, 0);
                    try {
                        return new File(name.reinterpret(Integer.MAX_VALUE).getString(0, UTF_16LE));
                    } finally {
                        CO_TASK_MEM_FREE.invokeExact(name);
                    }
                } finally {
                    call(item, RELEASE, FD_NONE);
                }
            } finally {
                call(dialog, RELEASE, FD_NONE);
            }
        } finally {
            if (initialized) CO_UNINITIALIZE.invokeExact();
        }
    }

    /** Calls method number {@code index} of a COM object. */
    private static int call(MemorySegment obj, int index, FunctionDescriptor fd, Object... args) throws Throwable {
        MemorySegment vtable = obj.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0).reinterpret(ADDRESS.byteSize() * (index + 1));
        MethodHandle mh = LINKER.downcallHandle(vtable.getAtIndex(ADDRESS, index), fd);
        Object[] all = new Object[args.length + 1];
        all[0] = obj;
        System.arraycopy(args, 0, all, 1, args.length);
        return (int) mh.invokeWithArguments(all);
    }

    private static void check(int hr, String what) throws Exception {
        if (hr < 0) throw new Exception(what + " failed: 0x" + Integer.toHexString(hr));
    }

    private static MemorySegment guid(Arena a, String text) {
        String h = text.replace("-", "");
        MemorySegment g = a.allocate(16);
        g.set(JAVA_INT_UNALIGNED, 0, (int) Long.parseLong(h.substring(0, 8), 16));
        g.set(JAVA_SHORT_UNALIGNED, 4, (short) Integer.parseInt(h.substring(8, 12), 16));
        g.set(JAVA_SHORT_UNALIGNED, 6, (short) Integer.parseInt(h.substring(12, 16), 16));
        for (int i = 0; i < 8; i++) g.set(JAVA_BYTE, 8 + i, (byte) Integer.parseInt(h.substring(16 + 2 * i, 18 + 2 * i), 16));
        return g;
    }

    // ------------------------------------------------------------------ windows

    /**
     * Finds the native handle of one of our windows by its window class and title. With
     * {@code exact} false, any visible-or-not window of this app is accepted as a fallback.
     */
    private static long hwndOf(Window w, boolean exact) {
        if (w == null || !w.isDisplayable()) return 0;
        String title = w instanceof Frame f ? f.getTitle() : w instanceof Dialog d ? d.getTitle() : null;
        String cls = w instanceof Dialog ? "SunAwtDialog" : "SunAwtFrame";
        long pid = ProcessHandle.current().pid();
        try (Arena a = Arena.ofConfined()) {
            MemorySegment clsName = a.allocateFrom(cls, UTF_16LE);
            MemorySegment pidOut = a.allocate(JAVA_INT);
            MemorySegment buf = a.allocate(1024);
            MemorySegment h = MemorySegment.NULL;
            long fallback = 0;
            for (int guard = 0; guard < 10000; guard++) {
                h = (MemorySegment) FIND_WINDOW_EX.invokeExact(MemorySegment.NULL, h, clsName, MemorySegment.NULL);
                if (h.address() == 0) break;
                int ignored = (int) GET_WINDOW_PID.invokeExact(h, pidOut);
                if ((pidOut.get(JAVA_INT, 0) & 0xFFFFFFFFL) != pid) continue;
                int n = (int) GET_WINDOW_TEXT.invokeExact(h, buf, 512);
                String text = n > 0 ? buf.getString(0, UTF_16LE) : "";
                if (title != null && title.equals(text)) return h.address();
                if (fallback == 0) fallback = h.address();
            }
            return exact ? 0 : fallback;
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    public void styleWindow(Window w, boolean dark, Color caption, Color text, Color border) {
        long h = hwndOf(w, true);
        if (h == 0) return;
        MemorySegment hwnd = MemorySegment.ofAddress(h);
        try (Arena a = Arena.ofConfined()) {
            MemorySegment v = a.allocate(JAVA_INT);
            v.set(JAVA_INT, 0, dark ? 1 : 0);
            if (dwm(hwnd, 20, v) < 0) dwm(hwnd, 19, v); // DWMWA_USE_IMMERSIVE_DARK_MODE (19 on older Windows 10)
            v.set(JAVA_INT, 0, colorRef(caption));
            dwm(hwnd, 35, v); // DWMWA_CAPTION_COLOR (Windows 11)
            v.set(JAVA_INT, 0, colorRef(text));
            dwm(hwnd, 36, v); // DWMWA_TEXT_COLOR
            v.set(JAVA_INT, 0, colorRef(border));
            dwm(hwnd, 34, v); // DWMWA_BORDER_COLOR
        } catch (Throwable ignored) {
            // purely cosmetic
        }
    }

    private static int dwm(MemorySegment hwnd, int attribute, MemorySegment value) throws Throwable {
        return (int) DWM_SET_ATTRIBUTE.invokeExact(hwnd, attribute, value, 4);
    }

    private static int colorRef(Color c) {
        return c.getRed() | (c.getGreen() << 8) | (c.getBlue() << 16);
    }
}
