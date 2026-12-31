package ee.vance.antimatter.mixin.animtex;

import ee.vance.antimatter.animtex.SectionSprites;
import ee.vance.antimatter.animtex.SpriteState;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class RenderSectionAnimMixin implements SectionSprites {
    @Unique
    private volatile SpriteState[] antimatter$sprites;

    @Override
    public SpriteState[] antimatter$sprites() {
        return antimatter$sprites;
    }

    @Override
    public void antimatter$setSprites(SpriteState[] sprites) {
        antimatter$sprites = sprites;
    }

    /** A new position: the old mesh is gone (reset to uncompiled), so is its sprite set. */
    @Inject(method = "setOrigin", at = @At("HEAD"))
    private void antimatter$moved(int x, int y, int z, CallbackInfo ci) {
        synchronized (this) {
            if (antimatter$sprites != null) {
                antimatter$sprites = null;
                ee.vance.antimatter.animtex.AnimTex.published();
            }
        }
    }

    /** Tracked meshes already invalidated on attach. A foreign mesh can turn empty space into an unknown. */
    @Inject(method = "setCompiled", at = @At("RETURN"))
    private void antimatter$published(SectionRenderDispatcher.CompiledSection mesh, CallbackInfo ci) {
        if (antimatter$sprites == null && mesh != SectionRenderDispatcher.CompiledSection.EMPTY) {
            ee.vance.antimatter.animtex.AnimTex.published();
        }
    }
}
