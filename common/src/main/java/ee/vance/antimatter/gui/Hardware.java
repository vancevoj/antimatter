package ee.vance.antimatter.gui;

import java.util.Locale;
import org.lwjgl.opengl.GL11;

/** Use only local display capabilities for the device default. */
final class Hardware {
    private Hardware() { }

    /** 0: weak, 1: usual, 2: strong. */
    static int strength() {
        String card = (GL11.glGetString(GL11.GL_VENDOR) + " " + GL11.glGetString(GL11.GL_RENDERER)).toLowerCase(Locale.ROOT);
        int cores = Runtime.getRuntime().availableProcessors();
        long memory = Runtime.getRuntime().maxMemory() >> 20;
        boolean own = card.contains("geforce") || card.contains("rtx") || card.contains("radeon rx") || card.contains("radeon pro") || card.contains("arc(tm) a") || card.contains("arc(tm) b") || card.contains("quadro");
        if (cores <= 4 || memory < 1400 || card.contains("llvmpipe")) return 0;
        return own && cores >= 8 && memory >= 1800 ? 2 : 1;
    }
}
