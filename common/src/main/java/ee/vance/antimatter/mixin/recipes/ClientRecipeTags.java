package ee.vance.antimatter.mixin.recipes;

import ee.vance.antimatter.sim.RecipeIndex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(net.minecraft.client.multiplayer.ClientPacketListener.class)
abstract class ClientRecipeTags {
    @Inject(method = "handleUpdateTags", at = @At("RETURN"))
    private void antimatter$tags(CallbackInfo ci) {
        RecipeIndex.tagsChanged();
    }
}
