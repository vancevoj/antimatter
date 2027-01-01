package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.Deferred;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemRenderer.class)
public abstract class ItemRendererGuardMixin {
    @Inject(method = {"render", "renderStatic"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void antimatter$skip(CallbackInfo ci) {
        if (Deferred.pending()) {
            ee.vance.antimatter.boot.NeedTime.early("item draw");
            ci.cancel();
        }
    }

    /**
     * A mod that asks for an item's model itself while models still load (Create's title screen button does, then
     * skips its icon on null) gets null instead of vanilla's NullPointerException on the missing model.
     */
    @Inject(method = "getModel", at = @At("HEAD"), cancellable = true, require = 0)
    private void antimatter$noModelYet(ItemStack stack, Level level, LivingEntity entity, int seed, CallbackInfoReturnable<BakedModel> cir) {
        if (Deferred.pending() && ((ItemRenderer) (Object) this).getItemModelShaper().getItemModel(stack) == null) {
            ee.vance.antimatter.boot.NeedTime.early("item model");
            cir.setReturnValue(null);
        }
    }
}
