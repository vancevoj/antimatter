package rip.antimatter.bench;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.world.WorldSettings.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import java.nio.file.Path;

public final class BenchGame {
    private BenchGame() {}

    static final class Limits {
        static final Limits NONE = new Limits(false, 260);
        private final boolean sync;
        private final int cap;
        Limits(boolean sync, int cap) { this.sync = sync; this.cap = cap; }
        boolean vsync() { return sync; }
        int maxFps() { return cap; }
    }

    static Limits limits(Minecraft mc) {
        return new Limits(mc.gameSettings.enableVsync, mc.gameSettings.limitFramerate);
    }
    static void limits(Minecraft mc, Limits choice) {
        mc.gameSettings.enableVsync = choice.vsync();
        mc.gameSettings.limitFramerate = choice.maxFps();
        Display.setVSyncEnabled(choice.vsync());
    }

    public static String version() { return "1.8.9"; }
    static String quality(Minecraft mc) { return mc.gameSettings.fancyGraphics ? "FANCY" : "FAST"; }
    static String driver() { return GL11.glGetString(GL11.GL_VERSION); }
    static String api() { return "OpenGL " + driver().split(" ")[0]; }
    static Path saves(Minecraft mc) { return mc.mcDataDir.toPath().resolve("saves"); }

    static void create(Minecraft mc, String id, long seed) {
        mc.launchIntegratedServer(id, id, new WorldSettings(seed, GameType.CREATIVE, true, false, WorldType.DEFAULT).enableCommands());
    }
    static String own(Minecraft mc) {
        IntegratedServer server = mc.getIntegratedServer();
        return server == null ? null : server.getFolderName();
    }
    static void leave(Minecraft mc) {
        if (mc.theWorld != null) mc.theWorld.sendQuittingDisconnectingPacket();
        mc.loadWorld(null);
        mc.displayGuiScreen(new GuiMainMenu());
    }
    static void eye(Minecraft mc, double[] pos) {
        EntityPlayer player = mc.thePlayer;
        player.capabilities.allowFlying = true;
        player.capabilities.isFlying = true;
        player.motionX = player.motionY = player.motionZ = 0;
        player.setLocationAndAngles(pos[0], pos[1], pos[2], (float) pos[3], (float) pos[4]);
        player.lastTickPosX = player.prevPosX = player.posX;
        player.lastTickPosY = player.prevPosY = player.posY;
        player.lastTickPosZ = player.prevPosZ = player.posZ;
        player.prevRotationYaw = player.rotationYaw;
        player.prevRotationPitch = player.rotationPitch;
        player.fallDistance = 0;
    }
}
