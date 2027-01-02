package rip.antimatter.scale;

import rip.antimatter.bench.Bench;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.frame.MouseHooks;
import rip.antimatter.gl.GL;
import rip.antimatter.shading.Shaders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Matrix4f;
import org.lwjgl.util.vector.Vector3f;

import java.nio.FloatBuffer;

/**
 * Two real world images and their cameras, depth and entity motion. The hand, buttons, pick ray and HUD
 * always use this frame's input. A screen, dimension or camera change immediately requests a new real frame.
 */
public final class FrameGen {
    private static final Vector3f X = new Vector3f(1, 0, 0), Y = new Vector3f(0, 1, 0);
    private static final FloatBuffer data = BufferUtils.createFloatBuffer(16);
    private static Camera last = new Camera(), older = new Camera();
    private static final Camera sample = new Camera();
    private static FloatBuffer entities;
    private static boolean capturing, interpolate, valid;
    private static int left, count, good, w, h;
    private static long revision, generated, real, latched;
    private static Entity owner;

    private FrameGen() {}

    static final class Camera {
        final WarpPass.Images images = new WarpPass.Images();
        final Matrix4f view = new Matrix4f(), inverse = new Matrix4f();
        double x, y, z;
        float yaw, pitch, eye;
        long time;

        void pose(Entity e, float t) {
            x = e.lastTickPosX + (e.posX - e.lastTickPosX) * t;
            y = e.lastTickPosY + (e.posY - e.lastTickPosY) * t;
            z = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * t;
            yaw = e.prevRotationYaw + (e.rotationYaw - e.prevRotationYaw) * t;
            pitch = e.prevRotationPitch + (e.rotationPitch - e.prevRotationPitch) * t;
            eye = e.getEyeHeight();
            time = System.nanoTime();
        }

        void between(Camera a, Camera b, float p) {
            x = a.x + (b.x - a.x) * p;
            y = a.y + (b.y - a.y) * p;
            z = a.z + (b.z - a.z) * p;
            yaw = a.yaw + wrapped(b.yaw - a.yaw) * p;
            pitch = a.pitch + (b.pitch - a.pitch) * p;
            eye = a.eye + (b.eye - a.eye) * p;
            time = a.time + (long) ((b.time - a.time) * (double) p);
        }

        void project(Camera basis) {
            view.load(basis.view);
            view.translate(new Vector3f(0, basis.eye, 0));
            view.rotate((float) Math.toRadians(-180 - basis.yaw), Y);
            view.rotate((float) Math.toRadians(pitch - basis.pitch), X);
            view.rotate((float) Math.toRadians(yaw + 180), Y);
            view.translate(new Vector3f(0, -eye, 0));
        }
    }

    private static float wrapped(float degrees) {
        return degrees - 360 * Math.round(degrees / 360);
    }

    private static boolean wanted() {
        return Feature.FRAMEGEN.on() || Feature.DRC_LATCH.on() || Feature.DRC_POINTS.on();
    }

    private static boolean allowed(Minecraft mc) {
        return wanted() && !rip.antimatter.frame.WindowReturn.fullFrame() && mc.thePlayer != null && mc.theWorld != null && mc.currentScreen == null && mc.inGameHasFocus
                && mc.getRenderViewEntity() == mc.thePlayer && mc.gameSettings.thirdPersonView == 0 && !mc.gameSettings.anaglyph
                && mc.thePlayer.isEntityAlive() && !mc.thePlayer.isPlayerSleeping() && !mc.isGamePaused()
                && !mc.entityRenderer.isShaderActive() && OpenGlHelper.isFramebufferEnabled()
                && Shaders.enabled() == null && Display.isActive() && GLContext.getCapabilities().OpenGL33
                && !Bench.inTrial() && !Boolean.getBoolean("antimatter.safe");
    }

    public static void reset() {
        left = good = 0;
        capturing = valid = false;
        owner = null;
        PresentPoint.clear();
    }

    static boolean begin(Minecraft mc, int width, int height) {
        if (!allowed(mc)) {
            if (owner != null) reset();
            return false;
        }
        if (owner != mc.thePlayer || revision != Config.revision() || w != mc.displayWidth || h != mc.displayHeight) reset();
        w = mc.displayWidth;
        h = mc.displayHeight;
        owner = mc.thePlayer;
        revision = Config.revision();
        interpolate = Feature.FRAMEGEN.on() && "interpolate".equals(Config.text("framegen.method", "extrapolate"));
        count = !Feature.FRAMEGEN.on() ? 1 : "4x".equals(Config.text("framegen.mode", "2x")) ? 4 : 2;
        try {
            WarpPass.ensure(older.images, last.images, width, height);
            if (entities == null) entities = BufferUtils.createFloatBuffer(9 * 256);
            entities.clear();
            capturing = true;
            valid = false;
            return true;
        } catch (LinkageError | RuntimeException failed) {
            fail(failed);
            return false;
        }
    }

    private static void matrix(int state, Matrix4f out) {
        data.clear();
        GL11.glGetFloat(state, data);
        out.load(data);
    }

    public static void camera(float partial) {
        if (!capturing) return;
        if (Feature.GL.on()) GL.sync();
        older.pose(owner, partial);
        matrix(GL11.GL_PROJECTION_MATRIX, older.view);
        matrix(GL11.GL_MODELVIEW_MATRIX, older.inverse);
        Matrix4f.mul(older.view, older.inverse, older.view);
        valid = Matrix4f.invert(older.view, older.inverse) != null;
    }

    public static void entity(Entity e, double x, double y, double z) {
        if (!capturing || !valid) return;
        if (Feature.DRC_POINTS.on()) PresentPoint.entity();
        AxisAlignedBB box = e.getEntityBoundingBox();
        if (box == null) return;
        double dx = e.posX - e.lastTickPosX, dy = e.posY - e.lastTickPosY, dz = e.posZ - e.lastTickPosZ;
        if (dx * dx + dy * dy + dz * dz < 1e-12) return;
        if (entities.remaining() < 9) {
            if (entities.capacity() >= 9 * 32768) return;
            FloatBuffer more = BufferUtils.createFloatBuffer(entities.capacity() * 2);
            entities.flip();
            more.put(entities);
            entities = more;
        }
        x -= e.posX;
        y -= e.posY;
        z -= e.posZ;
        entities.put((float) (box.minX + x - .2)).put((float) (box.minY + y - .1)).put((float) (box.minZ + z - .2));
        entities.put((float) (box.maxX + x + .2)).put((float) (box.maxY + y + .1)).put((float) (box.maxZ + z + .2));
        entities.put((float) (dx * 20)).put((float) (dy * 20)).put((float) (dz * 20));
    }

    private static boolean late(Minecraft mc) {
        if (!Feature.DRC_LATCH.on()) return false;
        MouseHooks.late(mc);
        float yaw = MouseHooks.yaw(mc), pitch = MouseHooks.pitch(mc);
        if (yaw == 0 && pitch == 0) return false;
        sample.yaw += Math.max(-20, Math.min(20, yaw));
        sample.pitch = Math.max(-90, Math.min(90, sample.pitch + Math.max(-20, Math.min(20, pitch))));
        latched++;
        return true;
    }

    static Framebuffer capture(Framebuffer world) {
        if (!capturing) return world;
        capturing = false;
        if (!valid) { reset(); return world; }
        Camera swap = older;
        older = last;
        last = swap;
        if (good > 0 && !near(last, older)) good = 0;
        good = Math.min(2, good + 1);
        try {
            WarpPass.begin();
            try {
                WarpPass.capture(last, entities);
                real++;
                left = interpolate && good < 2 ? 0 : count - 1;
                Camera source = interpolate && good == 2 ? older : last;
                sample.between(source, source, 1);
                if (late(Minecraft.getMinecraft())) {
                    sample.project(source);
                    return WarpPass.draw(source, source, sample, 1);
                }
                if (source == older) return WarpPass.draw(older, older, older, 1);
                return world;
            } finally { WarpPass.end(); }
        } catch (RuntimeException | LinkageError failed) {
            fail(failed);
            return world;
        }
    }

    static boolean running() { return owner != null && good > 0; }

    static Framebuffer turn(Minecraft mc) {
        if (!running() || !allowed(mc) || mc.thePlayer != owner || revision != Config.revision()
                || mc.displayWidth != w && !capturing || System.nanoTime() - last.time > 160000000L) return null;
        MouseHooks.late(mc);
        sample.pose(owner, mc.timer.renderPartialTicks);
        sample.yaw += MouseHooks.yaw(mc);
        sample.pitch = Math.max(-90, Math.min(90, sample.pitch + MouseHooks.pitch(mc)));
        if (!near(sample, last)) return null;
        sample.project(last);
        return WarpPass.draw(last, last, sample, 1);
    }

    private static boolean near(Camera a, Camera b) {
        double x = a.x - b.x, y = a.y - b.y, z = a.z - b.z;
        return a.time - b.time < 135000000L && x * x + y * y + z * z < 4
                && Math.abs(wrapped(a.yaw - b.yaw)) < 22 && Math.abs(a.pitch - b.pitch) < 22;
    }

    public static boolean generate(Minecraft mc, float t) {
        if (left <= 0) return false;
        if (owner != mc.thePlayer || w != mc.displayWidth || h != mc.displayHeight || revision != Config.revision() || !allowed(mc)) {
            reset();
            return false;
        }
        sample.pose(owner, t);
        if (!near(sample, last)) { reset(); return false; }
        float progress = interpolate ? (count - left) / (float) count : 1;
        if (interpolate) sample.between(older, last, progress);
        late(mc);
        sample.project(last);
        try {
            WarpPass.begin();
            Framebuffer generatedFrame;
            try { generatedFrame = WarpPass.draw(good > 1 ? older : last, last, sample, progress); }
            finally { WarpPass.end(); }
            RenderScale.present(generatedFrame);
            generated++;
            left--;
            return true;
        } catch (RuntimeException | LinkageError failure) {
            fail(failure);
            return false;
        }
    }

    private static void fail(Throwable t) {
        reset();
        if (Feature.FRAMEGEN.on()) Guard.fail(Feature.FRAMEGEN, "frame generation", t);
        if (Feature.DRC_POINTS.on()) Guard.fail(Feature.DRC_POINTS, "presentation", t);
        if (Feature.DRC_LATCH.on()) Guard.fail(Feature.DRC_LATCH, "late latch", t);
    }

    static void close() {
        reset();
        WarpPass.close(older.images, last.images);
        entities = null;
        PresentPoint.close();
    }
}
