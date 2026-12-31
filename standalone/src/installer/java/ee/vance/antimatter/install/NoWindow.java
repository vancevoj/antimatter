package ee.vance.antimatter.install;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** For a Java that cannot open windows (Linux packages called "headless", or no screen at all). */
final class NoWindow {
    private NoWindow() {
    }

    static boolean needed() {
        try {
            if (GraphicsEnvironment.isHeadless()) return true;
            GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
            return false;
        } catch (Throwable noToolkit) { // HeadlessException, AWTError, UnsatisfiedLinkError, NoClassDefFoundError
            return true;
        }
    }

    /** Says it in the terminal, and with the desktop's own message window where there is one: a double click has no terminal. */
    static void tell(String text) {
        System.out.println(text);
        if (System.getenv("DISPLAY") == null && System.getenv("WAYLAND_DISPLAY") == null) return;
        for (String[] c : new String[][]{{"kdialog", "--title", "Antimatter", "--msgbox"}, {"zenity", "--info", "--no-markup", "--title=Antimatter", "--text"}, {"xmessage", "-center"}}) {
            List<String> cmd = new ArrayList<String>(Arrays.asList(c));
            cmd.add(text);
            try {
                new ProcessBuilder(cmd).inheritIO().start().waitFor();
                return;
            } catch (Exception notInstalled) {
                // the next one
            }
        }
    }
}
