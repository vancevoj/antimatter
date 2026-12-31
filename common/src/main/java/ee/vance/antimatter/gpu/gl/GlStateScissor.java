package ee.vance.antimatter.gpu.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import net.neoforged.neoforge.client.GlStateBackup;

/** Vanilla's cached scissor enable, read without a GL query (NeoForge's backup reads the caches). */
final class GlStateScissor {
    private static final GlStateBackup PROBE = new GlStateBackup();

    private GlStateScissor() {
    }

    static boolean enabled() {
        GlStateManager._backupGlState(PROBE);
        return PROBE.scissorEnabled;
    }
}
