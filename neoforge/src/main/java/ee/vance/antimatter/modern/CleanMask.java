package ee.vance.antimatter.modern;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.RenderTargetDescriptor;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;

import java.lang.ref.WeakReference;

/**
 * Where a boat keeps the water out is drawn into a picture of its own, as large as the window, and the game empties it at
 * the beginning of every frame, boat or not. Here it is emptied when something got into it since the last time, by whoever:
 * another mod may have a picture of the same kind, and the game hands such pictures round.
 */
public final class CleanMask {
    private static WeakReference<GpuTexture> clean = new WeakReference<>(null);
    private static long left;

    private CleanMask() {
    }

    /** Only the water mask is a picture of one number per pixel that has to be empty first. */
    static boolean mask(RenderTargetDescriptor d) {
        return d.depth() == null && d.color() != null && d.color().format() == GpuFormat.R32_FLOAT && d.color().clearColor() != null;
    }

    /** Whether this picture is empty already. */
    public static boolean empty(RenderTargetDescriptor d, RenderTarget picture) {
        if (!Feature.CLEAN_MASK.on() || !mask(d) || clean.get() != picture.getColorTexture() || ShaderBridge.packActive()) return false;
        left++;
        return true;
    }

    /** The game has just emptied it. */
    public static void emptied(RenderTargetDescriptor d, RenderTarget picture) {
        if (!mask(d)) return;
        if (clean.get() != picture.getColorTexture()) clean = new WeakReference<>(picture.getColorTexture());
    }

    /** Something gets into this picture. */
    public static void into(GpuTexture picture) {
        if (clean.get() == picture) clean = new WeakReference<>(null);
    }
}
