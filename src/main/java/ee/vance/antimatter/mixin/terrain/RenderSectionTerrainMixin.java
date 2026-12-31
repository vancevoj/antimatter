package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.join.SectionBuffers;
import ee.vance.antimatter.terrain.SectionData;
import ee.vance.antimatter.terrain.Terrain;
import ee.vance.antimatter.terrain.TerrainBuffer;
import ee.vance.antimatter.terrain.TerrainSection;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Tags every chunk layer buffer (vanilla has five, mods may add more) with its section and layer index, frees region ranges when the section moves or is released. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionTerrainMixin implements TerrainSection {
    @Unique
    private SectionData antimatter$data;
    @Unique
    private volatile long antimatter$seq;

    @Override
    public SectionData antimatter$terrain() {
        return antimatter$data;
    }

    @Override
    public void antimatter$terrain(SectionData d) {
        antimatter$data = d;
    }

    @Override
    public long antimatter$compiledSeq() {
        return antimatter$seq;
    }

    @Override
    public void antimatter$compiledSeq(long seq) {
        antimatter$seq = seq;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$tag(CallbackInfo ci) {
        if (TerrainSection.View.making == 0) {
            return; // made by another mod, which draws it itself (ViewSectionsMixin)
        }
        SectionRenderDispatcher.RenderSection self = (SectionRenderDispatcher.RenderSection) (Object) this;
        if (self instanceof SectionBuffers.Slot slot && slot.antimatter$layers() != null) {
            return; // The layer factory tags its own results before the first worker can see them.
        }
        List<RenderType> layers = RenderType.chunkBufferLayers();
        for (int l = 0; l < layers.size(); l++) {
            if (self.getBuffer(layers.get(l)) instanceof TerrainBuffer tb) {
                tb.antimatter$own(self, l);
            }
        }
    }

    @Inject(method = "setOrigin", at = @At("HEAD"))
    private void antimatter$moved(int x, int y, int z, CallbackInfo ci) {
        if (antimatter$data != null) {
            Terrain.release((SectionRenderDispatcher.RenderSection) (Object) this);
        }
    }

    @Inject(method = "releaseBuffers", at = @At("HEAD"))
    private void antimatter$released(CallbackInfo ci) {
        if (antimatter$data != null) {
            Terrain.release((SectionRenderDispatcher.RenderSection) (Object) this);
        }
    }

    @Inject(method = "setCompiled", at = @At("RETURN"))
    private void antimatter$compiled(CallbackInfo ci) {
        Terrain.storeChanged(); // which layers are empty changed: draw lists build again
        if (antimatter$data != null) {
            Terrain.compiled((SectionRenderDispatcher.RenderSection) (Object) this);
        }
    }
}
