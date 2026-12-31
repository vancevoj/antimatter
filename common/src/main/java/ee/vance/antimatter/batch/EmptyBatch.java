package ee.vance.antimatter.batch;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.gui.IconBatch;
import ee.vance.antimatter.probe.Watch;
import ee.vance.antimatter.replay.Taint;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Vanilla removes one builder per fixed type even when a shared draw just emptied the whole source. */
public final class EmptyBatch {
    private static long checked;
    private static long skipped;

    private EmptyBatch() {
    }

    private static final class Hooks {
        static final Class<?> TYPE = check();

        private static Class<?> check() {
            try {
                String target = MultiBufferSource.BufferSource.class.getName();
                String who = ForeignPatches.observerExcept(target, "endBatch",
                        "(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/BufferBuilder;)V",
                        Set.of("getBuffer"));
                if (who != null) {
                    Guard.disable(Feature.EMPTY_BATCH, "another mod hooks buffer flushes (" + who + ")");
                    return null;
                }
                if (Feature.BATCH.onAtStart()) {
                    Guard.disable(Feature.EMPTY_BATCH, "render.batch can have additional draws waiting");
                    return null;
                }
                Class<?> type = Class.forName("net.minecraft.client.renderer.RenderType$CompositeRenderType", false,
                        RenderType.class.getClassLoader());
                if (type.getMethod("hashCode").getDeclaringClass() != Object.class) {
                    Guard.disable(Feature.EMPTY_BATCH, "render types have a custom hash function");
                    return null;
                }
                return type;
            } catch (Throwable t) {
                Guard.fail(Feature.EMPTY_BATCH, t);
                return null;
            }
        }
    }

    public static boolean skip(MultiBufferSource.BufferSource source, RenderType type, Map<?, ?> builders) {
        if (!Feature.EMPTY_BATCH.on()) {
            return false;
        }
        try {
            boolean skip = source.getClass() == MultiBufferSource.BufferSource.class
                    && empty(builders, type, Hooks.TYPE) && !Taint.on && !IconBatch.pending();
            if (Watch.on()) {
                checked++;
                if (skip) skipped++;
            }
            return skip;
        } catch (Throwable t) {
            Guard.fail(Feature.EMPTY_BATCH, t);
            return false;
        }
    }

    // Check again for each key. A draw or a custom render type can open another builder during this flush.
    static boolean empty(Map<?, ?> builders, Object key, Class<?> plainType) {
        return key != null && key.getClass() == plainType && builders.getClass() == HashMap.class && builders.isEmpty();
    }

    static String stats() {
        return Feature.EMPTY_BATCH.on() ? ", skipped " + skipped + " of " + checked + " fixed buffer calls while watching"
                : ", empty buffer shortcut off";
    }
}
