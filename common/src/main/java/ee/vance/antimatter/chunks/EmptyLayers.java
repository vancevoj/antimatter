package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Log;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;

import java.util.Set;

/** A custom layer never added to any compiled section cannot draw a section in any camera's pass. */
public final class EmptyLayers {
    private static volatile boolean allowed = true;
    private static boolean checked;

    private EmptyLayers() {}

    public static void compiled(Object section) throws ReflectiveOperationException {
        Class<?> c = section.getClass();
        if (c == CompiledSection.class) {
            return;
        }
        // The two singleton sentinels are built before their static fields can be read.
        if (!c.isAnonymousClass() || c.getEnclosingClass() != CompiledSection.class
                || c.getMethod("isEmpty", RenderType.class).getDeclaringClass() != CompiledSection.class) {
            stop("custom compiled section");
        }
    }

    public static void stop(String reason) {
        if (allowed) {
            allowed = false;
            Log.info("Layer lookups: retaining all section walks (" + reason + ")");
        }
    }

    /** Check once on the render thread. No metadata for our own target means the guard cannot be trusted. */
    private static boolean plain(Class<?> type, String mixin, Set<String> methods) {
        String owner = type.getName();
        if (ForeignPatches.registered(owner).stream().noneMatch(m -> m.getClassName().equals("ee.vance.antimatter.mixin.layerbits." + mixin))) {
            stop("missing hook metadata for " + owner);
            return false;
        }
        var hits = ForeignPatches.hits(owner, methods);
        if (type == LevelRenderer.class) {
            // Both boundaries still run. Keep the walk if a handler could consume the iterator as a local.
            hits.removeIf(EmptyLayers::outsideWalk);
        }
        if (!hits.isEmpty()) {
            stop("other injections into " + owner + " " + hits);
            return false;
        }
        return true;
    }

    static boolean outsideWalk(ForeignPatches.Hit hit) {
        return hit.boundaryOnly() && hit.desc().endsWith("Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V");
    }

    public static boolean skip(RenderType layer, ObjectArrayList<RenderSection> visible) {
        if (!allowed || !Feature.CHUNK_LAYER_BITS.on() || layer == RenderType.solid() || layer == RenderType.cutout()
                || layer == RenderType.cutoutMipped() || layer == RenderType.translucent() || layer == RenderType.tripwire()
                || visible.getClass() != ObjectArrayList.class || visible.isEmpty() || !LayerSet.neverAdded(layer)) {
            return false;
        }
        if (!checked) {
            if (!plain(CompiledSection.class, "CompiledSectionLayerBitsMixin", Set.of("<init>", "isEmpty"))
                    || !plain(RenderSection.class, "RenderSectionLayerBitsMixin", Set.of("getCompiled"))
                    || !plain(LevelRenderer.class, "LevelRendererLayerBitsMixin", Set.of("renderSectionLayer"))) {
                return false;
            }
            checked = true;
        }
        return allowed && LayerSet.neverAdded(layer);
    }
}
