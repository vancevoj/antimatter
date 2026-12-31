package ee.vance.antimatter.animtex;

import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.mixin.animtex.SpriteContentsUpload;
import net.minecraft.client.renderer.texture.TextureAtlas;

/**
 * Replay held sprite uploads as one batch, saving the guest binding once, even for a whole atlas.
 *
 * <p>Vulkan / renderpearl mapping: the upload becomes a buffer-to-image copy recorded before the first pass that
 * samples the atlas in the frame (the replay point is already "before the first terrain draw" or "before the item
 * quads are flushed"); there is no binding to save or restore.
 */
final class AnimTexGl {
    private AnimTexGl() {
    }

    private static java.lang.invoke.MethodHandle blend;
    private static boolean blendTried;

    /** Whether vanilla's interpolation blend can be called for a replay (looked up once; off if it cannot). */
    static boolean canBlend() {
        if (!blendTried) {
            blendTried = true;
            try {
                Class<?> data = Class.forName("net.minecraft.client.renderer.texture.SpriteContents$InterpolationData");
                Class<?> ticker = Class.forName("net.minecraft.client.renderer.texture.SpriteContents$Ticker");
                java.lang.reflect.Method m = data.getDeclaredMethod("uploadInterpolatedFrame", int.class, int.class, ticker);
                m.setAccessible(true);
                blend = java.lang.invoke.MethodHandles.lookup().unreflect(m)
                        .asType(java.lang.invoke.MethodType.methodType(void.class, Object.class, int.class, int.class, Object.class));
            } catch (Throwable t) {
                blend = null;
            }
        }
        return blend != null;
    }

    static int begin(TextureAtlas atlas) {
        var guest = Gpu.device().guest();
        int prev = guest.boundTexture2D();
        guest.bindTexture2D(atlas.getId());
        return prev;
    }

    static void end(int previous) {
        Gpu.device().guest().bindTexture2D(previous);
    }

    /** With the atlas bound, replay the last upload actually requested by the vanilla ticker. */
    static void replay(SpriteState s) {
        if (s.blendOwed) {
            try {
                blend.invokeExact(s.interpolation, s.x, s.y, s.ticker);
            } catch (Throwable t) {
                throw new IllegalStateException("interpolated animation replay failed", t);
            }
        } else {
            ((SpriteContentsUpload) (Object) s.contents).antimatter$upload(s.x, s.y, s.frameX, s.frameY, s.images);
        }
    }
}
