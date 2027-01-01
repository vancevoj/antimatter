package ee.vance.antimatter.oled;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Log;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * OLED entities ({@code oled.entities}), on top of {@code render.entityCull}.
 *
 * <ul>
 *   <li><b>Sealed proof</b> (stage 0): while the camera is sealed in ({@link OledView}), an entity or block entity
 *   whose box (grown by its shadow) touches no open block is hidden, whatever section it is in.</li>
 *   <li><b>Name tag only</b>: an entity the proofs say is hidden, kept only because something of it shows beyond its
 *   box (a name tag, drawn see-through; a leash), runs only that part: vanilla's base {@code EntityRenderer.render}
 *   (leash, NeoForge's name tag event, the renderer's own {@code renderNameTag}) inside the same render events a
 *   living renderer fires. No model, layers, shadow or fire. Only for renderers whose {@code render} is vanilla's
 *   (living, player, base) and only when no other mod patches those methods.</li>
 *   <li><b>Side effects</b>: an entity renderer seen to play a sound or spawn a particle while it renders (animation
 *   libraries fire keyframe sounds from the render pass), and any renderer of GeckoLib or AzureLib, is never
 *   culled by occlusion, so its sounds and particles run exactly as in vanilla.</li>
 * </ul>
 */
public final class OledEntities {
    private static final ReferenceOpenHashSet<Entity> TAG_ONLY = new ReferenceOpenHashSet<>();
    private static final Set<Class<?>> SIDE = ConcurrentHashMap.newKeySet();
    private static Entity rendering;
    private static boolean tagChecked;
    private static boolean tagUsable;
    private static MethodHandle baseRender;

    // stats
    private static long tagOnlyDrawn;
    private static long sealedCulled;
    private static long sealedBeCulled;

    private static final ClassValue<Boolean> LIBRARY = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null; c = c.getSuperclass()) {
                String n = c.getName();
                if (n.startsWith("software.bernie.geckolib.") || n.startsWith("mod.azure.azurelib.")) {
                    return true;
                }
            }
            return false;
        }
    };

    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                Method m = type.getMethod("shouldRender", Entity.class, Frustum.class, double.class, double.class, double.class);
                if (m.getDeclaringClass() != EntityRenderer.class) {
                    return false;
                }
                Class<?> d = type.getMethod("render", Entity.class, float.class, float.class, PoseStack.class, MultiBufferSource.class, int.class).getDeclaringClass();
                return d == EntityRenderer.class || d == LivingEntityRenderer.class || d == PlayerRenderer.class;
            } catch (Throwable t) {
                return false;
            }
        }
    };

    private OledEntities() {
    }

    /** renderLevel HEAD. */
    public static void newFrame() {
        TAG_ONLY.clear();
    }

    /** A renderer that must keep running when hidden (sounds or particles from its render pass). */
    public static boolean sideEffects(Class<?> renderer) {
        return LIBRARY.get(renderer) || SIDE.contains(renderer);
    }

    /** Around vanilla's per-entity render call: which entity is being drawn (its renderer is looked up only on a side effect). */
    public static void beginRender(Entity e) {
        rendering = e;
    }

    public static void endRender() {
        rendering = null;
    }

    /** A sound played or particle added on the render thread: if an entity renderer is running, remember it. */
    public static void sideEffect(String what) {
        Entity e = rendering;
        if (e == null) {
            return;
        }
        EntityRenderer<?> r = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(e);
        Class<?> c = r == null ? null : r.getClass();
        if (c != null && SIDE.add(c)) {
            Log.info("OLED entities: " + c.getName() + " makes " + what + " while it renders; its entities are never culled");
        }
    }

    /** Stage 0 for entities (see class note). */
    public static boolean sealedHidden(EntityRenderDispatcher dispatcher, Entity e, AABB box) {
        if (!OledSky.sealedThisFrame()) {
            return false;
        }
        double grow = Math.max(0.5, box.getXsize());
        boolean h = OledView.hidden(box.minX - grow, box.minY - 1.0, box.minZ - grow, box.maxX + grow, box.maxY + 0.5, box.maxZ + grow, 4096);
        if (h) {
            sealedCulled++;
        }
        return h;
    }

    /**
     * Stage 0 for block entities: the renderer's own render box (the box NeoForge's frustum test already trusts to
     * hold everything the renderer draws, beacon beams included), half a block of margin.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean sealedHiddenBlockEntity(net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher dispatcher,
                                                  net.minecraft.world.level.block.entity.BlockEntity be) {
        if (!OledSky.sealedThisFrame()) {
            return false;
        }
        net.minecraft.client.renderer.blockentity.BlockEntityRenderer r = dispatcher.getRenderer(be);
        return r != null && sealedHiddenBox(r.antimatter$getRenderBoundingBox(be));
    }

    private static boolean sealedHiddenBox(AABB box) {
        if (box.antimatter$isInfinite() || box.hasNaN()) {
            return false;
        }
        boolean h = OledView.hidden(box.minX - 0.5, box.minY - 0.5, box.minZ - 0.5, box.maxX + 0.5, box.maxY + 0.5, box.maxZ + 0.5, 4096);
        if (h) {
            sealedBeCulled++;
        }
        return h;
    }

    /** Hidden, and kept only for a name tag or a leash: may it be drawn as only those? */
    public static boolean tagOnlyEligible(EntityRenderDispatcher dispatcher, Entity e) {
        if (!(e.hasCustomName() || e instanceof Player || e instanceof Leashable l && l.getLeashHolder() != null)) {
            return false;
        }
        if (e.noCulling || e instanceof FishingHook || e instanceof Display || !usable()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (e == mc.getCameraEntity() || mc.shouldEntityAppearGlowing(e) || (mc.player != null && e.antimatter$hasCustomOutlineRendering(mc.player))) {
            return false;
        }
        EntityRenderer<?> r = dispatcher.getRenderer(e);
        return r != null && PLAIN.get(r.getClass()) && !sideEffects(r.getClass());
    }

    public static void markTagOnly(Entity e) {
        TAG_ONLY.add(e);
    }

    public static boolean tagOnly(Entity e) {
        return !TAG_ONLY.isEmpty() && TAG_ONLY.contains(e);
    }

    private static boolean usable() {
        if (!tagChecked) {
            tagChecked = true;
            try {
                // The tag-only path calls EntityRenderer.render itself, so other mods' injections there run with it.
                // LivingEntityRenderer and PlayerRenderer are not called for a hidden entity, as for one outside the
                // view in vanilla, so theirs need no check. The dispatcher's render places the entity before its
                // renderer runs (Sable turns entities on its ships there): a handler of it that runs before the
                // renderer (anything but a return or tail injection) would place the tag where vanilla does not.
                java.util.List<ForeignPatches.Hit> bad = new java.util.ArrayList<>();
                for (ForeignPatches.Hit h : ForeignPatches.hits("net/minecraft/client/renderer/entity/EntityRenderDispatcher", java.util.Set.of("render"))) {
                    if (!(h.kind().equals("Inject") && (h.at().equals("RETURN") || h.at().equals("TAIL")))) {
                        bad.add(h);
                    }
                }
                if (!bad.isEmpty()) {
                    Log.info("OLED entities: name tag only path off, other mods place or replace entity rendering: " + ForeignPatches.text(bad));
                    return false;
                }
                MethodHandles.Lookup l = MethodHandles.privateLookupIn(EntityRenderer.class, MethodHandles.lookup());
                baseRender = l.findSpecial(EntityRenderer.class, "render",
                        MethodType.methodType(void.class, Entity.class, float.class, float.class, PoseStack.class, MultiBufferSource.class, int.class),
                        EntityRenderer.class);
                tagUsable = true;
            } catch (Throwable t) {
                Log.warn("OLED entities: name tag only path unavailable: " + t);
            }
        }
        return tagUsable;
    }

    /** Draws only what of a hidden entity can show beyond its box (in place of EntityRenderDispatcher.render). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void renderTagOnly(EntityRenderDispatcher dispatcher, Entity e, double x, double y, double z, float yaw, float pt,
                                     PoseStack pose, MultiBufferSource buffers, int light) throws Throwable {
        EntityRenderer r = dispatcher.getRenderer(e);
        Vec3 off = r.getRenderOffset(e, pt);
        pose.pushPose();
        try {
            pose.translate(x + off.x(), y + off.y(), z + off.z());
            tagOnlyDrawn++;
            if (r instanceof PlayerRenderer pr && e instanceof AbstractClientPlayer p) {
                if (NeoForge.EVENT_BUS.post(new RenderPlayerEvent.Pre(p, pr, pt, pose, buffers, light)).isCanceled()) {
                    return;
                }
                living(pr, p, yaw, pt, pose, buffers, light);
                NeoForge.EVENT_BUS.post(new RenderPlayerEvent.Post(p, pr, pt, pose, buffers, light));
            } else if (r instanceof LivingEntityRenderer lr && e instanceof LivingEntity le) {
                living(lr, le, yaw, pt, pose, buffers, light);
            } else {
                baseRender.invoke(r, e, yaw, pt, pose, buffers, light);
            }
        } finally {
            pose.popPose();
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void living(LivingEntityRenderer r, LivingEntity e, float yaw, float pt, PoseStack pose, MultiBufferSource buffers, int light) throws Throwable {
        if (NeoForge.EVENT_BUS.post(new RenderLivingEvent.Pre(e, r, pt, pose, buffers, light)).isCanceled()) {
            return;
        }
        baseRender.invoke((EntityRenderer) r, (Entity) e, yaw, pt, pose, buffers, light);
        NeoForge.EVENT_BUS.post(new RenderLivingEvent.Post(e, r, pt, pose, buffers, light));
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "oled entities %s: %d drawn as name tag or leash only, %d entities and %d block entities hidden by the sealed proof, %d renderers kept for side effects",
                Feature.OLED_ENTITIES.on() ? "on" : "off", tagOnlyDrawn, sealedCulled, sealedBeCulled, SIDE.size());
    }
}
