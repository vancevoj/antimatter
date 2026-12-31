package ee.vance.antimatter.mixin.crowd;

import ee.vance.antimatter.crowd.Crowd;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.SkullBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player's head on a mob: its skin may still have to be fetched. */
@Mixin(value = SkullBlockRenderer.class, priority = 1300)
abstract class HeadCrowdMixin {
    @Inject(method = "getRenderType", at = @At("HEAD"))
    private static void antimatter$notHere(SkullBlock.Type type, ResolvableProfile profile, CallbackInfoReturnable<RenderType> cir) {
        if (profile != null) Crowd.bail();
    }
}
