package ee.vance.antimatter.mixin.model;

import ee.vance.antimatter.model.CubeSlot;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** One slot per cube for its precomputed corner data (filled on first render, immutable after). */
@Mixin(ModelPart.Cube.class)
public abstract class CubeMixin implements CubeSlot {
    @Unique
    private Object antimatter$data;

    @Override
    public Object antimatter$data() {
        return antimatter$data;
    }

    @Override
    public void antimatter$setData(Object data) {
        antimatter$data = data;
    }
}
