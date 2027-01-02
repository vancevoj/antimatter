package rip.antimatter.cull;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.*;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.*;
import net.minecraft.entity.passive.*;
import net.minecraft.tileentity.*;

/** Terrain occlusion for ordinary vanilla models. A previous hit is only a search hint.
 * When a wall or the camera moves, hiding anything requires a fresh proof in this pass. */
public final class EntityCull {
    private static final DrawnBlocks blocks = new DrawnBlocks();
    private static final SlabProof proof = new SlabProof();
    private static final double[] eye = new double[3];
    private static final int SIZE = 4096;
    private static final long[] keys = new long[SIZE];
    private static final int[] retry = new int[SIZE], layers = new int[SIZE];
    private static final byte[] axis = new byte[SIZE], misses = new byte[SIZE];
    private static int pass, probes, tested, hidden, tiles, covered, clipped;
    private static long allTested, allHidden, allTiles, allCovered, allClipped;
    private static Frustum frustum;
    private static Entity view;

    private EntityCull() {}

    // Forge can finish a frame with an empty translucent pass. Count both passes.
    private static long lastFrame = -1;
    private static int frameHidden, frameTested;

    public static String f3Short() {
        return rip.antimatter.early.F3Facts.part(frameHidden, frameTested, "hidden");
    }

    public static void begin(Entity camera, ICamera area, float partial) {
        if (view != null) end();
        long frame = rip.antimatter.frame.FrameTimeline.frameIndex();
        if (frame != lastFrame) {
            frameHidden = frameTested = 0;
            lastFrame = frame;
        }
        if (!Feature.ENTITY_CULL.on() || camera == null || !(area instanceof Frustum)) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.renderGlobal == null || mc.gameSettings.anaglyph
                || mc.getRenderManager().isDebugBoundingBox() || camera != mc.getRenderViewEntity()) return;
        try {
            GL.eye(eye);
            eye[0] += camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * partial;
            eye[1] += camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * partial;
            eye[2] += camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * partial;
            if (!(Math.abs(eye[0]) <= 30000000 && Math.abs(eye[2]) <= 30000000
                    && eye[1] >= -256 && eye[1] <= 512)) return;
            blocks.begin(mc);
            probes = tested = hidden = tiles = covered = clipped = 0;
            pass++;
            frustum = (Frustum)area;
            view = camera;
        } catch (RuntimeException | LinkageError problem) {
            fail(problem);
        }
    }

    public static void end() {
        if (view == null) return;
        view = null;
        frustum = null;
        blocks.end();
        frameTested += tested;
        frameHidden += hidden;
        allTested += tested;
        allHidden += hidden;
        allTiles += tiles;
        allCovered += covered;
        allClipped += clipped;
    }

    private static void fail(Throwable problem) {
        end();
        blocks.end();
        Guard.fail(Feature.ENTITY_CULL, "check terrain around entities", problem);
    }

    private static boolean ordinary(Class<?> type) {
        return type == EntityZombie.class || type == EntitySkeleton.class || type == EntityCreeper.class
                || type == EntitySpider.class || type == EntityCaveSpider.class || type == EntityPigZombie.class
                || type == EntityCow.class || type == EntitySheep.class || type == EntityPig.class
                || type == EntityChicken.class || type == EntityVillager.class || type == EntityBat.class
                || type == EntityWitch.class || type == EntityWolf.class || type == EntityOcelot.class;
    }

    private static final ClassValue<Boolean> GAME_RENDERER = new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> renderer) {
            String name = renderer.getName();
            return name.indexOf('.') < 0 || name.startsWith("net.minecraft.client.renderer.");
        }
    };

    public static boolean mob(RenderManager manager, Entity entity) {
        if (view == null || entity == null || entity == view || entity.ignoreFrustumCheck
                || entity.riddenByEntity != null || entity.ridingEntity != null || entity.isBurning()) return false;
        try {
            if (entity.hasCustomName() || entity.getAlwaysRenderNameTag()) return false;
            if (entity instanceof EntityLiving) {
                EntityLiving living = (EntityLiving)entity;
                if (!ordinary(living.getClass()) || living.getLeashed() || living.deathTime > 0) return false;
            } else if (entity.getClass() != EntityItem.class) return false;
            // Include limbs, bobbing items, the shadow and the full interpolation interval.
            double x = entity.posX, y = entity.posY, z = entity.posZ;
            double radius = Math.max(1.25, entity.width + .55);
            double height = Math.max(1.5, entity.height + .75);
            if (Math.abs(x - entity.lastTickPosX) + Math.abs(y - entity.lastTickPosY)
                    + Math.abs(z - entity.lastTickPosZ) > 4 || !(radius < 4 && height < 6)) return false;
            tested++;
            if (!prove((long)entity.getEntityId() << 1,
                    Math.min(x, entity.lastTickPosX) - radius, Math.min(y, entity.lastTickPosY) - 1.5,
                    Math.min(z, entity.lastTickPosZ) - radius, Math.max(x, entity.lastTickPosX) + radius,
                    Math.max(y, entity.lastTickPosY) + height, Math.max(z, entity.lastTickPosZ) + radius)) return false;
            Object renderer = manager.getEntityRenderObject(entity);
            if (renderer == null || !GAME_RENDERER.get(renderer.getClass())) return false;
            hidden++;
            return true;
        } catch (RuntimeException | LinkageError problem) {
            fail(problem);
            return false;
        }
    }

    public static boolean tile(TileEntityRendererDispatcher dispatcher, TileEntity tile) {
        if (view == null || tile == null || tile.isInvalid()) return false;
        try {
            Class<?> type = tile.getClass();
            if (type != TileEntityChest.class && type != TileEntityEnderChest.class
                    && type != TileEntitySign.class && type != TileEntitySkull.class && type != TileEntityBanner.class) return false;
            int x = tile.getPos().getX(), y = tile.getPos().getY(), z = tile.getPos().getZ();
            tiles++;
            boolean outside = !frustum.isBoxInFrustum(x - 1, y - 1, z - 1, x + 2, y + 2, z + 2);
            long key = ((long)x << 35) | ((z & 0x3ffffffL) << 9) | ((y & 255) << 1) | 1;
            if (!outside && !prove(key, x - 1, y - 1, z - 1, x + 2, y + 2, z + 2)) return false;
            Object renderer = dispatcher.getSpecialRenderer(tile);
            if (renderer == null || !GAME_RENDERER.get(renderer.getClass())) return false;
            if (outside) clipped++; else covered++;
            return true;
        } catch (RuntimeException | LinkageError problem) {
            fail(problem);
            return false;
        }
    }

    private static boolean prove(long key, double x, double y, double z, double x2, double y2, double z2) {
        long mix = (key ^ key >>> 29) * 0x9e3779b97f4a7c15L;
        int at = (int)(mix >>> 52);
        if (keys[at] != key) {
            keys[at] = key;
            axis[at] = -1;
            misses[at] = 0;
        } else if (misses[at] != 0 && retry[at] - pass > 0) {
            return false;
        }
        // Bound the cost in a crowd. An untested box always draws.
        if (probes >= 1024 || (misses[at] != 0 && probes >= 256)) return false;
        probes++;
        proof.hintAxis = axis[at];
        proof.hintLayer = layers[at];
        if (proof.hidden(eye[0], eye[1], eye[2], x, y, z, x2, y2, z2, blocks)) {
            axis[at] = (byte)proof.wonAxis;
            layers[at] = proof.wonLayer;
            misses[at] = 0;
            return true;
        }
        axis[at] = -1;
        int count = misses[at] = (byte)Math.min(4, misses[at] + 1);
        retry[at] = pass + (1 << count) + (at & 3);
        return false;
    }

    public static String stats() {
        return allHidden + "/" + allTested + " entities hidden, " + allCovered + "/" + allTiles
                + " block entities hidden, " + allClipped + " outside view";
    }
}
