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

    public static String version() { return "1.7.10"; }
    static String quality(Minecraft mc) { return mc.gameSettings.fancyGraphics ? "FANCY" : "FAST"; }
    static String driver() { return GL11.glGetString(GL11.GL_VERSION); }
    static String api() { return "OpenGL " + driver().split(" ")[0]; }
    static Path saves(Minecraft mc) { return mc.mcDataDir.toPath().resolve("saves"); }

    static void create(Minecraft mc, String id, long seed) {
        mc.launchIntegratedServer(id, id, new WorldSettings(seed, GameType.CREATIVE, true, false, WorldType.DEFAULT).enableCommands());
    }
    /** Only our own stage instructions in the newly created, private benchmark world. */
    static void command(IntegratedServer server, String command) {
        net.minecraft.world.WorldServer scene = server.worldServerForDimension(0);
        if (command.startsWith("fill ")) {
            String[] parts = command.split(" ");
            int x0 = Integer.parseInt(parts[1]), y0 = Integer.parseInt(parts[2]), z0 = Integer.parseInt(parts[3]);
            int x1 = Integer.parseInt(parts[4]), y1 = Integer.parseInt(parts[5]), z1 = Integer.parseInt(parts[6]);
            net.minecraft.block.Block block = net.minecraft.block.Block.getBlockFromName(parts[7]);
            if (block == null) throw new IllegalArgumentException("Missing scene block " + parts[7]);
            int data = parts.length > 8 ? Integer.parseInt(parts[8]) : 0;
            for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++)
                scene.setBlock(x, y, z, block, data, 2);
        } else if (command.startsWith("kill ")) {
            boolean items = command.endsWith("type=Item]");
            for (Object value : scene.loadedEntityList.toArray()) {
                net.minecraft.entity.Entity entity = (net.minecraft.entity.Entity) value;
                if (!(entity instanceof EntityPlayer) && (!items || entity instanceof net.minecraft.entity.item.EntityItem))
                    entity.setDead();
            }
        } else if (server.getCommandManager().executeCommand(server, command) == 0 && command.startsWith("summon ")) {
            throw new IllegalStateException("Could not build the benchmark crowd");
        }
    }

    static boolean visible(Minecraft mc, Stage stage) {
        if (stage == Stage.CROWD) {
            if (mc.theWorld.getBlock(16, 199, 16) != net.minecraft.init.Blocks.grass) return false;
            int present = 0;
            for (Object value : mc.theWorld.loadedEntityList) {
                if (!(value instanceof net.minecraft.entity.EntityLiving)) continue;
                net.minecraft.entity.Entity e = (net.minecraft.entity.Entity) value;
                if (!e.isDead && e.posY >= 198 && e.posY <= 210 && e.posX >= -1 && e.posX <= 33
                        && e.posZ >= -1 && e.posZ <= 33) present++;
            }
            return present >= 250;
        }
        if (stage == Stage.STORAGE) {
            int present = 0;
            for (Object value : mc.theWorld.loadedTileEntityList) {
                net.minecraft.tileentity.TileEntity te = (net.minecraft.tileentity.TileEntity)value;
                if (te.yCoord >= 199 && te.yCoord <= 216 && te.xCoord >= 0 && te.xCoord <= 31
                        && te.zCoord >= -1 && te.zCoord <= 31) present++;
            }
            return present >= 500;
        }
        return mc.theWorld.blockExists(-40, 64, 0);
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
