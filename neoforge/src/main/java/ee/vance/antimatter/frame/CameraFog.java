package ee.vance.antimatter.frame;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * frame.lessGarbage: the fog type at the camera, worked out once per camera setup.
 *
 * <p>Vanilla asks {@code Camera.getFluidInCamera} 5 to 7 times a frame (fog colour, terrain and sky fog, field of view
 * twice, sky). Each call reads the fluid at the camera's block and then walks the five near plane points, building
 * the plane and each point as new vectors and positions, with a fluid and a block read per point. Between two camera
 * setups the answer can only change if the camera, its world, the window or the field of view changed (blocks change
 * in ticks and packets, before the frame's setup): those are the key, compared on every call, and any difference asks
 * vanilla again. Every 64th repeat is also asked of vanilla and compared; a difference turns the feature off.
 */
public final class CameraFog {
    private static final int CHECK_EVERY = 64;
    private static int epoch;
    private static int memoEpoch = -1;
    private static Camera camera;
    private static BlockGetter level;
    private static boolean initialized;
    private static double x, y, z;
    private static float fx, fy, fz, lx, ly, lz, ux, uy, uz;
    private static int width, height, fov;
    private static FogType memo;
    private static int repeats;

    private CameraFog() {
    }

    /** {@code Camera.setup} HEAD: a new frame's camera (or another camera): nothing kept counts any more. */
    public static void setup() {
        epoch++;
    }

    public static FogType get(Camera c, Operation<FogType> original) {
        if (!Feature.FRAME_GARBAGE.on() || !RenderSystem.isOnRenderThread()) {
            return original.call();
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            Vec3 p = c.getPosition();
            Vector3f f = c.getLookVector();
            Vector3f l = c.getLeftVector();
            Vector3f u = c.getUpVector();
            int w = mc.getWindow().getWidth();
            int h = mc.getWindow().getHeight();
            int v = mc.options.fov().get();
            BlockGetter lv = ((CameraView) c).antimatter$level();
            boolean init = c.isInitialized();
            if (memoEpoch == epoch && c == camera && lv == level && init == initialized && p.x == x && p.y == y && p.z == z
                    && f.x == fx && f.y == fy && f.z == fz && l.x == lx && l.y == ly && l.z == lz && u.x == ux && u.y == uy && u.z == uz
                    && w == width && h == height && v == fov) {
                if (++repeats % CHECK_EVERY == 0) {
                    FogType check = original.call();
                    if (check != memo) {
                        Guard.fail(Feature.FRAME_GARBAGE, new IllegalStateException("fog type at the camera " + memo + ", vanilla " + check));
                        return check;
                    }
                }
                return memo;
            }
            FogType r = original.call();
            memoEpoch = epoch;
            camera = c;
            level = lv;
            initialized = init;
            x = p.x;
            y = p.y;
            z = p.z;
            fx = f.x;
            fy = f.y;
            fz = f.z;
            lx = l.x;
            ly = l.y;
            lz = l.z;
            ux = u.x;
            uy = u.y;
            uz = u.z;
            width = w;
            height = h;
            fov = v;
            memo = r;
            return r;
        } catch (Throwable t) {
            Guard.fail(Feature.FRAME_GARBAGE, t);
            memoEpoch = -1;
            return original.call();
        }
    }

    /** The camera's world (mixin accessor). */
    public interface CameraView {
        BlockGetter antimatter$level();
    }

    private static Boolean fogForeign;
    private static final java.lang.invoke.MethodHandle IS_ENABLED;

    static {
        java.lang.invoke.MethodHandle h = null;
        try {
            Class<?> fn = Class.forName("net.minecraft.client.renderer.FogRenderer$MobEffectFogFunction");
            h = java.lang.invoke.MethodHandles.privateLookupIn(fn, java.lang.invoke.MethodHandles.lookup())
                    .findVirtual(fn, "isEnabled", java.lang.invoke.MethodType.methodType(boolean.class, net.minecraft.world.entity.LivingEntity.class, float.class))
                    .asType(java.lang.invoke.MethodType.methodType(boolean.class, Object.class, net.minecraft.world.entity.LivingEntity.class, float.class));
        } catch (Throwable t) {
            ee.vance.antimatter.core.Log.warn("frame.lessGarbage: the fog function search stays vanilla's (" + t + ")");
        }
        IS_ENABLED = h;
    }

    /**
     * FogRenderer.getPriorityFogFunction: vanilla's list, in order, the first whose isEnabled says yes (null: none).
     * Returns false when vanilla's own code should answer.
     */
    public static boolean priorityFog(java.util.List<?> list, net.minecraft.world.entity.Entity entity, float partialTick,
                                      org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Object> cir) {
        if (!Feature.FRAME_GARBAGE.on() || IS_ENABLED == null || foreignFog()) {
            return false;
        }
        try {
            Object found = null;
            if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
                for (int i = 0, n = list.size(); i < n; i++) {
                    Object f = list.get(i);
                    if ((boolean) IS_ENABLED.invokeExact(f, living, partialTick)) {
                        found = f;
                        break;
                    }
                }
            }
            cir.setReturnValue(found);
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.FRAME_GARBAGE, t);
            return false;
        }
    }

    private static boolean foreignFog() {
        Boolean f = fogForeign;
        if (f == null) {
            String hit = ee.vance.antimatter.core.ForeignPatches.touching("net/minecraft/client/renderer/FogRenderer", "getPriorityFogFunction");
            fogForeign = f = hit != null;
            if (hit != null) {
                ee.vance.antimatter.core.Log.info("frame.lessGarbage: the fog function search stays vanilla's (" + hit + ")");
            }
        }
        return f;
    }

    private static net.minecraft.client.renderer.chunk.RenderRegionCache spareCache;

    /** LevelRenderer.compileSections's new region cache: the kept one, emptied (render thread only). */
    public static net.minecraft.client.renderer.chunk.RenderRegionCache regionCache(Operation<net.minecraft.client.renderer.chunk.RenderRegionCache> original) {
        if (!Feature.FRAME_GARBAGE.on() || !RenderSystem.isOnRenderThread()) {
            return original.call();
        }
        net.minecraft.client.renderer.chunk.RenderRegionCache c = spareCache;
        if (c == null) {
            c = spareCache = original.call();
        } else {
            ((ee.vance.antimatter.mixin.lessgarbage.RegionCacheAccess) c).antimatter$chunks().clear();
        }
        return c;
    }

    private static Boolean layersForeign;

    /**
     * GuiLayerManager.renderInner without its events, when no listener would see them: true when the layers were drawn
     * here (vanilla's loop otherwise). Steps aside when another mod changes renderInner.
     */
    public static boolean silentLayers(java.util.List<net.neoforged.neoforge.client.gui.GuiLayerManager.NamedLayer> layers,
                                       net.minecraft.client.gui.GuiGraphics graphics, net.minecraft.client.DeltaTracker delta) {
        if (!Feature.FRAME_GARBAGE.on()) {
            return false;
        }
        Boolean f = layersForeign;
        if (f == null) {
            String hit = ee.vance.antimatter.core.ForeignPatches.touching("net/neoforged/neoforge/client/gui/GuiLayerManager", "renderInner");
            layersForeign = f = hit != null;
            if (hit != null) {
                ee.vance.antimatter.core.Log.info("frame.lessGarbage: HUD layer events stay vanilla's (" + hit + ")");
            }
        }
        if (f || !ee.vance.antimatter.events.FastBus.silent(net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Pre.class)
                || !ee.vance.antimatter.events.FastBus.silent(net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Post.class)) {
            return false;
        }
        graphics.pose().pushPose();
        for (int i = 0, n = layers.size(); i < n; i++) {
            layers.get(i).layer().render(graphics, delta);
            graphics.pose().translate(0.0F, 0.0F, net.neoforged.neoforge.client.gui.GuiLayerManager.Z_SEPARATION);
        }
        graphics.pose().popPose();
        return true;
    }

    private static volatile int biomeColorsState; // 0 unknown, 1 ours, -1 vanilla's

    /** Whether Biome.getGrassColor and getFoliageColor take the path without a lambda and a boxed number (any thread). */
    public static boolean biomeColors() {
        if (!Feature.FRAME_GARBAGE.on()) {
            return false;
        }
        int s = biomeColorsState;
        if (s == 0) {
            String hit = ee.vance.antimatter.core.ForeignPatches.touching("net/minecraft/world/level/biome/Biome", "getGrassColor");
            String hit2 = ee.vance.antimatter.core.ForeignPatches.touching("net/minecraft/world/level/biome/Biome", "getFoliageColor");
            s = hit == null && hit2 == null ? 1 : -1;
            if (s < 0) {
                ee.vance.antimatter.core.Log.info("frame.lessGarbage: biome colours stay vanilla's (" + (hit != null ? hit : hit2) + ")");
            }
            biomeColorsState = s;
        }
        return s > 0;
    }

    private static volatile int fluidSourceState; // 0 unknown, 1 may skip, -1 never

    /** Whether no listener would see a CreateFluidSourceEvent now (its default answer is then the event's result). */
    public static boolean fluidSourceSilent() {
        if (!Feature.FRAME_GARBAGE.on()) {
            return false;
        }
        int s = fluidSourceState;
        if (s == 0) {
            String hit = ee.vance.antimatter.core.ForeignPatches.touching("net/neoforged/neoforge/event/EventHooks", "canCreateFluidSource");
            s = hit == null ? 1 : -1;
            if (hit != null) {
                ee.vance.antimatter.core.Log.info("frame.lessGarbage: the fluid source event stays posted (" + hit + ")");
            }
            fluidSourceState = s;
        }
        return s > 0 && ee.vance.antimatter.events.FastBus.silent(net.neoforged.neoforge.event.level.block.CreateFluidSourceEvent.class);
    }
}
