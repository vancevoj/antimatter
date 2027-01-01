package ee.vance.antimatter.bench;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.system.macosx.ObjCRuntime;
import org.lwjgl.system.windows.WindowsLibrary;
import org.lwjgl.system.windows.User32;

/**
 * A picture on the clipboard. The game itself can only copy text. Windows and macOS are asked directly, through their own clipboard functions and without any
 * other program. Linux has no such function for a picture: there the two usual tools offer it, for as long as it is wanted.
 */
final class Clip {
    private static final int CF_DIB = 8, MOVEABLE = 2;

    private Clip() {
    }

    static boolean direct(String os) {
        String s = os.toLowerCase(Locale.ROOT);
        return s.contains("win") && !s.contains("darwin") || s.contains("mac");
    }

    /** Windows and macOS, on the render thread. True: the picture is on the clipboard. */
    static boolean direct(String os, byte[] png, Picture.Image image) {
        return os.toLowerCase(Locale.ROOT).contains("mac") ? mac(png) : windows(png, image);
    }

    /** A picture as Windows' own programs read it: the head of a bitmap file without its first part, 24 bits a pixel, the lowest line first. */
    static ByteBuffer dib(Picture.Image image) {
        int w = image.w(), h = image.h(), line = w * 3 + 3 & ~3;
        ByteBuffer b = ByteBuffer.allocate(40 + line * h).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(40).putInt(w).putInt(h).putShort((short) 1).putShort((short) 24).putInt(0).putInt(line * h).putInt(0).putInt(0).putInt(0).putInt(0);
        int[] argb = image.argb();
        for (int y = 0; y < h; y++) {
            int at = 40 + (h - 1 - y) * line;
            for (int x = 0; x < w; x++, at += 3) {
                int c = argb[y * w + x];
                b.put(at, (byte) c).put(at + 1, (byte) (c >> 8)).put(at + 2, (byte) (c >> 16));
            }
        }
        return b.position(0);
    }

    private static boolean windows(byte[] png, Picture.Image image) {
        SharedLibrary user = User32.getLibrary();
        try (WindowsLibrary kernel = new WindowsLibrary("kernel32.dll")) {
            long open = address(user, "OpenClipboard"), close = address(user, "CloseClipboard"), empty = address(user, "EmptyClipboard"), set = address(user, "SetClipboardData");
            long window = JNI.callP(address(user, "GetActiveWindow"));   // the game's: a button in it was clicked, and this is its thread
            int format;
            ByteBuffer name = MemoryUtil.memUTF16("PNG");
            try {
                format = JNI.callPI(MemoryUtil.memAddress(name), address(user, "RegisterClipboardFormatW"));
            } finally {
                MemoryUtil.memFree(name);
            }
            // Another program may be looking at the clipboard right now.
            for (int i = 0; JNI.callPI(window, open) == 0; i++) {
                if (i == 5) return false;
                Thread.sleep(4);
            }
            try {
                if (JNI.callI(empty) == 0) return false;
                boolean ok = give(kernel, set, CF_DIB, dib(image));
                if (format != 0) give(kernel, set, format, ByteBuffer.wrap(png));   // for programs that know it: with every pixel as it is
                return ok;
            } finally {
                JNI.callI(close);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** The memory belongs to Windows as soon as it has taken it. */
    private static boolean give(SharedLibrary kernel, long set, int format, ByteBuffer bytes) {
        long free = address(kernel, "GlobalFree"), memory = JNI.callPP(MOVEABLE, (long) bytes.remaining(), address(kernel, "GlobalAlloc"));
        if (memory == 0) return false;
        long at = JNI.callPP(memory, address(kernel, "GlobalLock"));
        if (at == 0) {
            JNI.callPP(memory, free);
            return false;
        }
        MemoryUtil.memByteBuffer(at, bytes.remaining()).put(bytes);
        JNI.callPI(memory, address(kernel, "GlobalUnlock"));
        if (JNI.callPP(format, memory, set) != 0) return true;
        JNI.callPP(memory, free);
        return false;
    }

    private static boolean mac(byte[] png) {
        long send = address(ObjCRuntime.getLibrary(), "objc_msgSend");
        long pool = JNI.invokePPP(ObjCRuntime.objc_getClass("NSAutoreleasePool"), ObjCRuntime.sel_getUid("new"), send);
        ByteBuffer bytes = MemoryUtil.memAlloc(png.length), type = MemoryUtil.memUTF8("public.png");
        try {
            bytes.put(png).flip();
            long board = JNI.invokePPP(ObjCRuntime.objc_getClass("NSPasteboard"), ObjCRuntime.sel_getUid("generalPasteboard"), send);
            long data = JNI.invokePPPPP(ObjCRuntime.objc_getClass("NSData"), ObjCRuntime.sel_getUid("dataWithBytes:length:"), MemoryUtil.memAddress(bytes), (long) png.length, send);
            long name = JNI.invokePPPP(ObjCRuntime.objc_getClass("NSString"), ObjCRuntime.sel_getUid("stringWithUTF8String:"), MemoryUtil.memAddress(type), send);
            if (board == 0 || data == 0 || name == 0) return false;
            JNI.invokePPP(board, ObjCRuntime.sel_getUid("clearContents"), send);
            return JNI.invokePPPPZ(board, ObjCRuntime.sel_getUid("setData:forType:"), data, name, send);
        } finally {
            MemoryUtil.memFree(bytes);
            MemoryUtil.memFree(type);
            JNI.invokePPV(pool, ObjCRuntime.sel_getUid("drain"), send);
        }
    }

    private static long address(SharedLibrary library, String function) {
        long a = library.getFunctionAddress(function);
        if (a == 0) throw new UnsatisfiedLinkError(function);
        return a;
    }

    /** Linux: the tools that offer a picture, best first. {@code file} is a PNG. */
    static List<ProcessBuilder> tools(String wayland, String x11, Path file) {
        var out = new ArrayList<ProcessBuilder>();
        if (wayland != null && !wayland.isBlank()) out.add(new ProcessBuilder("wl-copy", "--type", "image/png").redirectInput(file.toFile()));
        if (x11 != null && !x11.isBlank()) out.add(new ProcessBuilder("xclip", "-selection", "clipboard", "-t", "image/png", "-i", file.toAbsolutePath().toString()));
        return out;
    }

    /** Linux, not on the render thread. True: the picture is on the clipboard. */
    static boolean offer(Path file) {
        for (ProcessBuilder b : tools(System.getenv("WAYLAND_DISPLAY"), System.getenv("DISPLAY"), file)) {
            Process p = null;
            try {
                // They stay alive as long as the picture is offered. They must not hold a pipe of the game.
                p = b.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                if (p.waitFor(12, TimeUnit.SECONDS) && p.exitValue() == 0) return true;
                p.destroy();
            } catch (IOException e) {
                // not installed: the next way
            } catch (InterruptedException e) {
                if (p != null) p.destroy();
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }
}
