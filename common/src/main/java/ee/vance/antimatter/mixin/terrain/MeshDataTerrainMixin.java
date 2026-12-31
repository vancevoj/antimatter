package ee.vance.antimatter.mixin.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.terrain.MeshPrep;
import ee.vance.antimatter.terrain.TerrainMesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MeshData.class)
abstract class MeshDataTerrainMixin implements TerrainMesh {
    @Unique
    private volatile MeshPrep.Info antimatter$info;
    @Unique
    private volatile int[] antimatter$ext;

    @Override
    public int[] antimatter$ext() {
        return antimatter$ext;
    }

    @Override
    public void antimatter$ext(int[] quadInfo) {
        antimatter$ext = quadInfo;
    }

    @Unique
    private volatile Object antimatter$extFor;

    @Override
    public Object antimatter$extFor() {
        return antimatter$extFor;
    }

    @Override
    public void antimatter$extFor(Object terrainVertex) {
        antimatter$extFor = terrainVertex;
    }

    @org.spongepowered.asm.mixin.Unique
    private volatile boolean antimatter$copiesOnly;

    @Override
    public boolean antimatter$copiesOnly() {
        return antimatter$copiesOnly;
    }

    @Override
    public void antimatter$copiesOnly(boolean only) {
        antimatter$copiesOnly = only;
    }

    @Override
    public MeshPrep.Info antimatter$info() {
        return antimatter$info;
    }

    @Override
    public void antimatter$info(MeshPrep.Info info) {
        antimatter$info = info;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$closed(CallbackInfo ci) {
        MeshPrep.Info info = antimatter$info;
        if (info != null) {
            ee.vance.antimatter.terrain.Terrain.meshClosed(info);
        }
    }
}
