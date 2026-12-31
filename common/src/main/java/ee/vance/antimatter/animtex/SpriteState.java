package ee.vance.antimatter.animtex;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;

/** One animated block atlas sprite: when something last needed it, whether it may ever skip, its upload owed. */
public final class SpriteState {
    final SpriteContents contents;
    /** Some path we do not track per frame used it: it animates exactly as vanilla from now on. */
    volatile boolean sticky;
    /** Animation tick (blocks atlas) in which a visible section last needed it. */
    volatile int lastUsedTick;
    /** Membership in the render thread's distinct visible sprites. */
    boolean listed;
    /** Ordinary block animation with vanilla contents and atlas coordinates. */
    boolean menuEligible;
    // the newest upload that was held back (replayed before the sprite is next drawn)
    boolean dirty;
    int x;
    int y;
    int frameX;
    int frameY;
    NativeImage[] images;
    // or, newer than any held upload: an interpolation blend skipped (replayed by blending for the ticker's state)
    boolean blendOwed;
    Object interpolation;
    Object ticker;

    SpriteState(SpriteContents contents, int tick) {
        this.contents = contents;
        this.lastUsedTick = tick;
    }

    boolean mayHold(int tick, boolean knownTerrain, boolean menu) {
        return (knownTerrain || menu && menuEligible) && !sticky && tick - lastUsedTick >= 2;
    }

    void retire() {
        dirty = false;
        blendOwed = false;
        menuEligible = false;
        images = null;
        interpolation = null;
        ticker = null;
    }

    /** Any read of the sprite's UVs or its quads' vertex data, on any thread. */
    public void touch() {
        if (sticky) {
            AnimTex.stickyRead(this);
        } else {
            AnimTex.touched(this);
        }
    }
}
