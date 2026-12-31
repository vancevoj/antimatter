package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.gpu.*;
import ee.vance.antimatter.early.HardwareDefaults;
import ee.vance.antimatter.machine.Machine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Arrays;

/**
 * Retain distant color and depth at full resolution. The opaque copy
 * stays available even if an uninterrupted frame also supplies a combined
 * copy with translucent terrain. Never splice terrain at
 * a distance boundary. If any nearby terrain enters, draw the whole pass.
 */
public final class DistantSurface {
    private static final int USE = GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_RENDER_ATTACHMENT;
    private static final Matrix4f last = new Matrix4f();
    private static final Matrix4f sample = new Matrix4f();
    private static final float[] fog = new float[4];
    private static final EarlyDepth eligible = new EarlyDepth();
    private static RenderTarget main, kept;
    private static GpuTexture color, depth;
    private static int fb, attachment, width, height, version, layers;
    private static double sx, sy, sz, px, py, pz, minW;
    private static long valid, stamp, tick, start, used, saved;
    private static RenderTarget combined;
    private static GpuTexture combinedColor, combinedDepth;
    private static long combinedSource, combinedUses, combinedSaves, interruptions;
    // The combined capture of combinedSource is the bytes of kept: nothing changed main between the two copy points.
    private static boolean combinedIsKept;
    private static long combinedKeptSaves;
    private static boolean watch, early, saveCombined, allowCombined;
    private static int surfaceLayers;
    private static final net.neoforged.neoforge.client.GlStateBackup clearState =
            new net.neoforged.neoforge.client.GlStateBackup();
    private static boolean pendingDepth, fastCapture;
    private static long depthSaved, depthRead;
    private static float nearFog, farFog;
    private static boolean reuse, capture, blocked;
    /** The opaque layers of a frame to keep are drawn and Distant Land comes next: the copy is taken after it, so whoever takes the copy over has the land too. */
    private static boolean beforeLand;
    private static long solidFrame, lastStart, stationaryUses;
    private static boolean stationary;

    private static long glideFrame = -1, glides;
    private static boolean smooth;

    // A moving camera cannot reuse last frame's indirect visibility switches.
    // Choose the normal travel path in advance. All validity checks still run
    // on the actual draw, including changes in pose and arriving geometry.
    static boolean preferReuse(long frame) {
        return smooth && glideFrame == frame - 1 && !OcclusionGate.measuring()
                && Feature.TERRAIN_SURFACE.on();
    }

    static boolean movingRoom(long elapsed, double displacement, double limit) {
        return elapsed > 0 && elapsed <= 5_000_000L / 3
                && displacement > 0 && displacement * 3 < limit;
    }

    static boolean hasStationaryView() {
        return stationary && valid != 0;
    }

    // Never spend two surface transfers late in a tick if even one
    // reuse is unlikely. The actual tick, not this estimate, expires it.
    static boolean captureInTick(long interval, float partial) {
        return partial >= 0 && partial < 1 && (1.0 - partial) * 50_000_000 > 1.5 * interval;
    }

    static boolean fixedView(boolean travelling, long interval, double dx, double dy, double dz) {
        return !travelling && interval > 0 && interval <= 18_000_000L
                && dx == 0 && dy == 0 && dz == 0;
    }

    private static Object shape;
    private static int prevVersion;
    private static long boundsStamp;
    private static double range, bx, by, bz;
    private static final Matrix4f rangeView = new Matrix4f();
    private static int rows;
    private static long area, full, driftUses;
    // Compare against the original draw so successive changes cannot accumulate.
    static boolean sameFog(float[] from, float[] current) {
        if (current.length != 4 || from.length != 4 || from[3] != current[3]) return false;
        for (int i = 0; i < 3; i++)
            if (!(Math.abs(from[i] - current[i]) <= 1f / 2048)) return false;
        return true;
    }
    private DistantSurface() {}

    // Only distant views can use the extra margin. Cap the translation
    // by both the fraction of the screen and the existing single-use bound.
    static double distanceLimit(double base, double depth, int pixels) {
        if (!(depth > 24)) return base;
        double ceiling = Math.max(base, Math.min(1.45, pixels / 680.0));
        return base + (ceiling - base) * Math.min(1, (depth - 24) / 16);
    }

    // For a visible point with old normalized coordinate a, its new
    // coordinate is (a*w + dx)/(w + dw). Bound its displacement using
    // |a| <= 1 and a positive lower bound on w. The same bound applies
    // in reverse to newly entering points using the new coordinate.
    static double shift(Matrix4fc m, double x, double y, double z, double w, int width, int height) {
        double dw = Math.abs(m.m03() * x + m.m13() * y + m.m23() * z);
        if (!(w > dw)) return Double.POSITIVE_INFINITY;
        double dx = Math.abs(m.m00() * x + m.m10() * y + m.m20() * z);
        double dy = Math.abs(m.m01() * x + m.m11() * y + m.m21() * z);
        return Math.max(width * (dx + dw), height * (dy + dw)) * 0.5 / (w - dw);
    }

    /**
     * A visible point obeys |X| and |Y| <= W in clip space. Invert the
     * three rows mapping camera-relative position to X, Y and W. For
     * each world axis, distance from the eye cannot exceed W times the
     * sum of absolute row coefficients, even at a screen corner.
     */
    static final class Cone {
        private final org.joml.Matrix3d inv = new org.joml.Matrix3d();
        private final org.joml.Vector3d offset = new org.joml.Vector3d();
        private double kx, ky, kz;

        boolean set(Matrix4fc m) {
            inv.set(m.m00(), m.m01(), m.m03(), m.m10(), m.m11(), m.m13(), m.m20(), m.m21(), m.m23());
            if (!(Math.abs(inv.determinant()) > .0001)) return false;
            inv.invert();
            offset.set(m.m30(), m.m31(), m.m33()).mul(inv);
            kx = scale(inv.m00(), inv.m10(), inv.m20());
            ky = scale(inv.m01(), inv.m11(), inv.m21());
            kz = scale(inv.m02(), inv.m12(), inv.m22());
            return offset.isFinite() && inv.isFinite();
        }

        private static double scale(double x, double y, double z) {
            return .9999 / (Math.abs(x) + Math.abs(y) + Math.abs(z));
        }

        double lower(double x, double y, double z, double hx, double hy, double hz) {
            double a = (Math.abs(x + offset.x) - hx - 1.1) * kx;
            double b = (Math.abs(y + offset.y) - hy - 1.1) * ky;
            double c = (Math.abs(z + offset.z) - hz - 1.1) * kz;
            return Math.max(a, Math.max(b, c));
        }
    }

    private static ee.vance.antimatter.events.FastBus.Registrations stages;

    private static boolean standardStages() {
        stages = ee.vance.antimatter.boot.BusListeners.standardWorldStages();
        return stages != null;
    }

    private static final DistantAnimals animals = new DistantAnimals();
    private static RenderTarget herd;
    private static GpuTexture herdColor, herdDepth;
    private static int storedAnimals, acceptedAnimals;
    private static boolean groupCandidate, drawingAnimals, underWater, animalDraw;
    private static long animalUses, animalCaptures, animalFallbacks;

    private static boolean waitingAnimals() {
        return watch && early && storedAnimals > 0 && !underWater;
    }

    public static boolean deferAnimal(net.minecraft.world.entity.Entity entity, double x, double y, double z, float pt) {
        if (!watch || !(reuse ? waitingAnimals() : groupCandidate)) return false;
        try {
            if (animals.accept(entity, acceptedAnimals, x, y, z, pt, sample, width, height, rows, reuse)) {
                ++acceptedAnimals;
                drawingAnimals = !reuse;
                return reuse;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_SURFACE, t);
        }
        interrupt();
        return false;
    }

    public static void beforeElements() {
        if (watch && drawingAnimals && RenderSystem.getShader() != null
                && RenderSystem.getShader() == net.minecraft.client.renderer.GameRenderer.getRendertypeEntityCutoutNoCullShader()) {
            animalDraw = true;
            return;
        }
        interrupt();
    }

    public static boolean completeAnimals(int held) {
        if (waitingAnimals()) {
            if (storedAnimals == held && held == acceptedAnimals) {
                underWater = true;
                animalUses++;
                return true;
            }
            animalFallbacks++;
            interrupt();
        }
        return false;
    }

    // Preserve the real depth and colour before water for any unexpected
    // late draw, even after the entire animal list has matched.
    public static void afterAnimals() {
        if (!drawingAnimals) return;
        drawingAnimals = false;
        if (!watch || !animalDraw || !Gpu.device().guest().drawsWhole(main)) {
            interrupt();
            return;
        }
        try {
            if (herd == null) {
                var d = Gpu.device();
                int texture = d.guest().boundTexture2D();
                try {
                    herdColor = d.createTexture("animals", USE, GpuFormat.RGBA8, width, height);
                    herdDepth = d.createTexture("animal depth", USE, GpuFormat.DEPTH_VANILLA, width, height);
                    herd = d.createTarget("animals", herdColor, herdDepth);
                    if (!d.describe(herd).sameAttachments(d.describe(kept))) throw new IllegalStateException("Animal target format");
                } finally {
                    d.guest().bindTexture2D(texture);
                }
            }
            Gpu.device().encoder().copySurface(main, herd, rows);
            storedAnimals = acceptedAnimals;
            animalCaptures++;
        } catch (Throwable t) {
            close();
            Guard.fail(Feature.TERRAIN_SURFACE, t);
        }
    }

    static void newFrame() {
        groupCandidate = drawingAnimals = underWater = animalDraw = false;
        acceptedAnimals = 0;
        pendingDepth = watch = early = saveCombined = beforeLand = false;
    }

    // The separate outline target is cleared even on frames without entities.
    public static void beforeClear(int target, boolean clearsDepth) {
        if (!watch && !pendingDepth || target >= 0 && target != fb) return;
        if (!early && pendingDepth && target == fb && clearsDepth && Gpu.device().guest().drawsWhole(main)) {
            RenderSystem.backupGlState(clearState);
            if (clearState.depthMask) {
                pendingDepth = false;
                depthSaved++;
                return;
            }
        }
        interrupt();
    }

    // A new entity, the selection outline, breaking overlay, block entity
    // replay or other draw needs opaque depth before it can run. Disarm
    // before copying. A framebuffer copy can itself invoke a game hook.
    public static void interrupt() {
        beforeLand = false; // somebody draws between the terrain and the land: this frame is not kept
        if (!watch && !pendingDepth) return;
        watch = false;
        if (early || pendingDepth) {
            // Before water a draw needs the original opaque layer. After
            // water, color is final and the first reader needs just depth.
            RenderTarget src = early ? (underWater ? herd : kept) : combinedTarget();
            int aspects = early ? CommandEncoder.ASPECT_COLOR | CommandEncoder.ASPECT_DEPTH : CommandEncoder.ASPECT_DEPTH;
            if (early) interruptions++;
            else depthRead++;
            early = pendingDepth = false;
            try {
                Gpu.device().encoder().copySurface(src, main, rows, aspects);
            } catch (Throwable failure) {
                // Try the framebuffer path once before leaving the ordinary renderer in charge.
                try {
                    Gpu.device().encoder().copy(src, main, 0, 0, width, rows, aspects);
                } catch (Throwable fallback) {
                    failure.addSuppressed(fallback);
                }
                close();
                Guard.fail(Feature.TERRAIN_SURFACE, failure);
            }
        }
    }

    static boolean retainedCutout(RenderType type, long frame) {
        return reuse && frame == solidFrame && (type == RenderType.cutoutMipped() || type == RenderType.cutout());
    }

    static boolean skip(RenderType type, boolean ready, long frame, int store, Matrix4fc proj,
                        double x, double y, double z) {
        if (type == RenderType.translucent()) {
            if (watch && !waitingAnimals() && ready && frame == solidFrame && store == version
                    && Terrain.stockTranslucent() && !Minecraft.useShaderTransparency()
                    && Gpu.device().guest().drawsWhole(main) && sample.equals(ScreenRect.matrix())) {
                watch = false;
                if (early) {
                    if (pendingDepth) {
                        // First use of the composite. Interruptions before this point
                        // restore opaque terrain directly, without a redundant copy.
                        pendingDepth = false;
                        try {
                            Gpu.device().encoder().copySurface(combinedTarget(), main, rows, CommandEncoder.ASPECT_COLOR);
                        } catch (Throwable error) {
                            watch = true;
                            interrupt();
                            Guard.fail(Feature.TERRAIN_SURFACE, error);
                            return false;
                        }
                        pendingDepth = true;
                    }
                    early = false;
                    combinedUses++;
                    return true;
                }
                saveCombined = valid == frame;
            } else interrupt();
            return false;
        }
        if (type != RenderType.solid()) return retainedCutout(type, frame);
        interrupt();
        newFrame();
        capture = reuse = false;
        solidFrame = frame;
        if (blocked || !ready || !Feature.TERRAIN_SURFACE.on()) {
            valid = 0;
            return false;
        }
        try {
            return begin(frame, store, proj, x, y, z);
        } catch (Throwable t) {
            close();
            Guard.fail(Feature.TERRAIN_SURFACE, t);
            return false;
        }
    }

    private static boolean begin(long frame, int store, Matrix4fc proj, double x, double y, double z) {
        if (allowCombined && !stages.unchanged()) {
            combinedSource = 0;
            allowCombined = false;
        }
        long source = valid;
        valid = 0;
        long now = System.nanoTime();
        long interval = now - lastStart;
        lastStart = now;
        double dx = px - x, dy = py - y, dz = pz - z;
        px = x;
        py = y;
        pz = z;
        boolean fixed = fixedView(Terrain.movingFast, interval, dx, dy, dz) && !OcclusionGate.measuring();
        boolean extended = Feature.LONGER_REUSE.on();
        if (!fixed && !extended && (interval <= 0 || interval > 2_400_000L)) return false;
        double limit = extended ? 0.98 : 0.72;
        // A single use can offset a capture on a slow GPU.
        // Permit this only on the next frame within the same expiry.
        boolean single = !fixed && interval > 2_400_000L;
        double motion = single ? 1.45 : limit;
        boolean canSave = fixed || interval > 0 && interval <= 4_900_000L;
        if (!canSave && (source <= 0 || now - start >= 5_000_000L)) return false;
        Minecraft mc = Minecraft.getInstance();
        long gathered = Occlusion.surfaceStamp();
        if (gathered < 0 && !fixed && (interval > 5_000_000L / 3 || OcclusionGate.measuring())) return false;
        if (gathered == 0 || mc.level == null || mc.screen != null || !mc.options.getCameraType().isFirstPerson()
                || ee.vance.antimatter.api.ShaderBridge.packActive() || ee.vance.antimatter.present.DirectPresent.active
                || !Terrain.stockCutouts() || !eligible.eligible() || !EarlyDepth.perspective(ScreenRect.matrix())) return false;
        var t = mc.getMainRenderTarget();
        Matrix4fc m = ScreenRect.matrix();
        boolean steady = last.equals(m);
        last.set(m);
        if (!steady) return false;
        if (boundsStamp != gathered || prevVersion != store || !rangeView.equals(m) || Math.abs(x - bx) + Math.abs(y - by) + Math.abs(z - bz) > 1) {
            boundsStamp = gathered;
            prevVersion = store;
            bx = x;
            by = y;
            bz = z;
            rangeView.set(m);
            range = Occlusion.surfaceDepth(x, y, z, m);
        }
        if (!(range > 12) || !(proj.m00() > 0 && proj.m11() > 0)) return false;
        double w = range;
        if (!single) limit = distanceLimit(limit, Math.min(w, minW), t.height);
        double displacement = shift(m, dx, dy, dz, w, t.width, t.height);
        if (!(displacement < motion)) return false;
        if (!fixed && !Terrain.movingFast && movingRoom(interval, displacement, limit)) {
            smooth = glideFrame == frame - 1;
            glideFrame = frame;
        }
        // A negative stamp means the active visibility test owns the commands.
        if (!fixed && gathered < 0) return false;
        if (kept == null || fb != t.frameBufferId || attachment != t.getDepthTextureId()
                || width != t.width || height != t.height) {
            close();
            if (!allocate(t)) {
                blocked = true;
                return false;
            }
            source = 0;
        }
        if (fixed && !allowCombined) return false;
        long game = mc.level.getGameTime();
        if (source > 0 && frame > source && now - start >= 0 && now - start < (fixed ? 48_000_000L : 5_000_000L)
                && fixed == stationary && (!fixed || sx == x && sy == y && sz == z && Occlusion.unchangedCommands()
                && Arrays.equals(fog, RenderSystem.getShaderFogColor()))
                && stamp == gathered && store == version && game == tick && sample.equals(m)
                && shape == RenderSystem.getShaderFogShape() && nearFog == RenderSystem.getShaderFogStart() && farFog == RenderSystem.getShaderFogEnd()
                && sameFog(fog, RenderSystem.getShaderFogColor())
                && shift(m, sx - x, sy - y, sz - z, Math.min(w, minW), width, height) < (single && frame == source + 1 ? motion : limit)) {
            boolean both = combinedSource == source && !Minecraft.useShaderTransparency() && Terrain.stockTranslucent();
            pendingDepth = both && mc.gameRenderer.currentEffect() == null;
            if (!pendingDepth) Gpu.device().encoder().copySurface(both ? combinedTarget() : kept, main, rows);
            watch = early = both;
            area += rows; full += height;
            valid = single ? 0 : source;
            used++;
            if (fixed) stationaryUses++;
            else if (!Terrain.movingFast) glides++;
            if (!Arrays.equals(fog, RenderSystem.getShaderFogColor())) driftUses++;
            return reuse = true;
        }
        if (!canSave || fixed && !captureInTick(interval, mc.getTimer().getGameTimeDeltaPartialTick(false))) return false;
        rows = (int) Math.min(height, Math.ceil((Occlusion.surfaceTop + 1) * 0.5 * height) + 5);
        version = store;
        tick = game;
        stamp = gathered;
        sample.set(m);
        sx = x;
        sy = y;
        sz = z;
        minW = w;
        shape = RenderSystem.getShaderFogShape();
        nearFog = RenderSystem.getShaderFogStart();
        farFog = RenderSystem.getShaderFogEnd();
        System.arraycopy(RenderSystem.getShaderFogColor(), 0, fog, 0, 4);
        start = now;
        layers = 0;
        stationary = fixed;
        groupCandidate = allowCombined && surfaceLayers >= 3 && !fixed && DistantAnimals.worthSaving(interval, displacement);
        fastCapture = extended && !single;
        capture = true;
        return false;
    }

    // Only combine transfers on frames likely to reuse the view more than once.
    private static void storeSurface(RenderTarget target) {
        var encoder = Gpu.device().encoder();
        if (fastCapture) {
            encoder.copy(main, target, 0, 0, width, rows, CommandEncoder.ASPECT_COLOR | CommandEncoder.ASPECT_DEPTH);
        } else {
            encoder.copySurface(main, target, rows);
        }
    }

    /** Where the combined capture of combinedSource lives. */
    private static RenderTarget combinedTarget() {
        return combinedIsKept ? kept : combined;
    }

    /**
     * The combined capture equals the opaque one byte for byte when, after the opaque copy, nothing reached main: no
     * animal group drew (the only draw that leaves watch set), and the translucent layer issued no draw call.
     * Watch still set at the translucent layer means no other draw, clear, blit or read touched main since the copy.
     */
    static boolean sameAsOpaque(boolean translucentDrewNothing, int animalsAccepted, int animalsStored, boolean animalDrew) {
        return translucentDrewNothing && animalsAccepted == 0 && animalsStored == 0 && !animalDrew;
    }

    static void drawn(RenderType type, long frame, int store) {
        drawn(type, frame, store, false);
    }

    static void drawn(RenderType type, long frame, int store, boolean drewNothing) {
        if (type == RenderType.translucent() && saveCombined) {
            saveCombined = false;
            if (frame == valid && store == version && Gpu.device().guest().drawsWhole(main)) {
                try {
                    if (sameAsOpaque(drewNothing, acceptedAnimals, storedAnimals, animalDraw || drawingAnimals)) {
                        combinedIsKept = true;
                        combinedSource = frame;
                        combinedSaves++;
                        combinedKeptSaves++;
                        return;
                    }
                    if (combined == null) allocateCombined();
                    if (combined != null) {
                        combinedIsKept = false;
                        storeSurface(combined);
                        combinedSource = frame;
                        combinedSaves++;
                    }
                } catch (Throwable t) {
                    close();
                    Guard.fail(Feature.TERRAIN_SURFACE, t);
                }
            }
            return;
        }
        if (!capture || frame != solidFrame) return;
        if (type == RenderType.solid()) layers = 1;
        else if (type == RenderType.cutoutMipped() && layers == 1) layers = 2;
        else if (type == RenderType.cutout() && layers == 2 && store == version) {
            capture = false;
            if (ee.vance.antimatter.land.LandHooks.coming()) beforeLand = true;
            else keep();
        } else capture = false;
    }

    /** Distant Land of this frame is in the picture, or there is none after all. */
    public static void landDrawn() {
        if (!beforeLand) return;
        beforeLand = false;
        keep();
    }

    private static void keep() {
        try {
            if (!Gpu.device().guest().drawsWhole(main)) return;
            storeSurface(kept);
            area += rows; full += height;
            valid = solidFrame;
            storedAnimals = 0;
            watch = allowCombined && !Minecraft.useShaderTransparency() && Terrain.stockTranslucent();
            saved++;
        } catch (Throwable t) {
            close();
            Guard.fail(Feature.TERRAIN_SURFACE, t);
        }
    }

    private static void allocateCombined() {
        var d = Gpu.device();
        int texture = d.guest().boundTexture2D();
        try {
            combinedColor = d.createTexture("combined terrain", USE, GpuFormat.RGBA8, width, height);
            combinedDepth = d.createTexture("combined terrain depth", USE, GpuFormat.DEPTH_VANILLA, width, height);
            combined = d.createTarget("combined terrain", combinedColor, combinedDepth);
            if (!d.describe(combined).sameAttachments(d.describe(kept))) {
                freeCombined();
            }
        } finally {
            d.guest().bindTexture2D(texture);
        }
    }

    private static void freeCombined() {
        newFrame();
        allowCombined = false;
        stages = null;
        combinedSource = 0;
        combinedIsKept = false;
        storedAnimals = 0;
        if (herd != null) herd.close();
        if (herdColor != null) herdColor.close();
        if (herdDepth != null) herdDepth.close();
        herd = null;
        herdColor = herdDepth = null;
        if (combined != null) combined.close();
        if (combinedColor != null) combinedColor.close();
        if (combinedDepth != null) combinedDepth.close();
        combined = null;
        combinedColor = combinedDepth = null;
    }

    private static boolean allocate(com.mojang.blaze3d.pipeline.RenderTarget t) {
        var d = Gpu.device();
        if (t.width <= 0 || t.height <= 0 || (long)t.width * t.height > 4096L * 2160) return false;
        main = d.vanillaTarget(t);
        var format = d.describe(main);
        if (format.samples() != 0 || format.stencilBits() != 0 || format.depthBits() < 24) return false;
        int texture = d.guest().boundTexture2D();
        try {
            width = t.width;
            height = t.height;
            surfaceLayers = HardwareDefaults.surfaceLayers(Machine.gpuKind, Machine.vramKb,
                    Machine.TOTAL_RAM, Machine.MAX_HEAP, width, height);
            allowCombined = surfaceLayers >= 2 && standardStages();
            fb = t.frameBufferId;
            attachment = t.getDepthTextureId();
            color = d.createTexture("terrain surface", USE, GpuFormat.RGBA8, width, height);
            depth = d.createTexture("terrain surface depth", USE, GpuFormat.DEPTH_VANILLA, width, height);
            kept = d.createTarget("terrain surface", color, depth);
            if (d.describe(kept).sameAttachments(format)) return true;
            close();
            return false;
        } finally {
            d.guest().bindTexture2D(texture);
        }
    }

    static String report() {
        return "Distant surface: " + saved + " captures and " + used + " reuses, " + area + "/" + full + " rows, " + driftUses + " fog"
                + ", layer budget " + surfaceLayers + ", combined " + allowCombined + " " + combinedSaves + "/" + combinedUses
                + " (" + combinedKeptSaves + " without a copy" + ") interrupted " + interruptions + " depth " + depthSaved + "/" + depthRead + " animals " + animalCaptures + "/" + animalUses + "/" + animalFallbacks + " stationary " + stationaryUses + " slow travel " + glides;
    }

    static void close() {
        freeCombined();
        valid = boundsStamp = 0;
        smooth = false;
        glideFrame = -1;
        blocked = false;
        capture = reuse = false;
        if (kept != null) kept.close();
        if (color != null) color.close();
        if (depth != null) depth.close();
        main = kept = null;
        color = depth = null;
    }
}
