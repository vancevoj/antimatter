package ee.vance.antimatter.mixin.oled;

import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.terrain.OledMesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(MeshData.class)
abstract class MeshDataOledMixin implements OledMesh {
    @Unique
    private volatile int antimatter$oledGen = -1;

    @Override
    public int antimatter$oledGen() {
        return antimatter$oledGen;
    }

    @Override
    public void antimatter$oledGen(int gen) {
        antimatter$oledGen = gen;
    }
}
