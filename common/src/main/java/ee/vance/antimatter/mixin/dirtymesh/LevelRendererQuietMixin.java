package ee.vance.antimatter.mixin.dirtymesh;

import ee.vance.antimatter.terrain.QuietChange;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A client block change no section mesh can show marks no remesh (QuietChange). */
@Mixin(LevelRenderer.class)
abstract class LevelRendererQuietMixin {
    @Inject(method = "blockChanged", at = @At("HEAD"), cancellable = true)
    private void antimatter$quiet(BlockGetter level, BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        if (QuietChange.quiet((LevelRenderer) (Object) this, level, pos, oldState, newState)) {
            ci.cancel();
        }
    }
}
