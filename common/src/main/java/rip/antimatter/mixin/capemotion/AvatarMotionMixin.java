package rip.antimatter.mixin.capemotion;

import rip.antimatter.capes.CapeMotion;
import rip.antimatter.capes.CapeWearer;
import net.minecraft.client.entity.ClientAvatarState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** One place per player (or mannequin) for how the cape hangs. */
@Mixin(ClientAvatarState.class)
public abstract class AvatarMotionMixin implements CapeWearer {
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
