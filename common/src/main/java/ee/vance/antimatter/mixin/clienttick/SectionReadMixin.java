package ee.vance.antimatter.mixin.clienttick;

import ee.vance.antimatter.modern.AnimateTick;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A section read from a packet keeps its palette object but not what is in it. */
@Mixin(LevelChunkSection.class)
abstract class SectionReadMixin {
    @Inject(method = "read", at = @At("RETURN"))
    private void antimatter$refilled(FriendlyByteBuf buffer, CallbackInfo ci) {
        AnimateTick.refilled((LevelChunkSection) (Object) this);
    }
}
