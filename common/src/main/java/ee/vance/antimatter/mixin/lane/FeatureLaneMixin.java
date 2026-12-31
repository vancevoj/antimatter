package ee.vance.antimatter.mixin.lane;

import ee.vance.antimatter.lane.LaneHolders;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.GameRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(FeatureRenderDispatcher.class)
public abstract class FeatureLaneMixin implements LaneHolders.Draw {
    @Shadow @Final @Mutable private GameRenderState gameRenderState;

    @Override
    public void antimatter$drawFrom(GameRenderState s) {
        gameRenderState = s;
    }
}
