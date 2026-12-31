package ee.vance.antimatter.mixin.capemotion;

import ee.vance.antimatter.capes.CapeDrawn;
import ee.vance.antimatter.capes.CapeMotion;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
public abstract class AvatarDrawnMixin implements CapeDrawn {
    @Unique
    private CapeMotion antimatter$motion;
    @Unique
    private double antimatter$distance;

    @Override
    public CapeMotion antimatter$cape() {
        return antimatter$motion;
    }

    @Override
    public double antimatter$away() {
        return antimatter$distance;
    }

    @Override
    public void antimatter$cape(CapeMotion motion, double awaySquared) {
        antimatter$motion = motion;
        antimatter$distance = awaySquared;
    }
}
