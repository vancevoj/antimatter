package ee.vance.antimatter.mixin.capemotion;

import ee.vance.antimatter.capes.CapeMotion;
import ee.vance.antimatter.capes.CapeWearer;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** One place per player for how the cape hangs. */
@Mixin(AbstractClientPlayer.class)
public abstract class PlayerCapeMixin implements CapeWearer {
    @Unique
    private CapeMotion antimatter$motion;

    @Override
    public CapeMotion antimatter$cape() {
        return antimatter$motion;
    }

    @Override
    public void antimatter$cape(CapeMotion motion) {
        antimatter$motion = motion;
    }
}
