package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** Sentinel: held and used items, keyed on the stack read (phase 3). */
@Mixin(LivingEntity.class)
public abstract class TaintLivingEntityMixin {
    @ModifyReturnValue(require = 0, method = "getItemInHand", at = @At("RETURN"))
    private ItemStack antimatter$livinghand(ItemStack v, @Local(argsOnly = true) InteractionHand arg) {
        if (Taint.on) {
            Taint.read(Site.LIVING_HAND, (Object) this, arg, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getMainHandItem", at = @At("RETURN"))
    private ItemStack antimatter$livingmainhand(ItemStack v) {
        if (Taint.on) {
            Taint.read(Site.LIVING_MAIN_HAND, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getOffhandItem", at = @At("RETURN"))
    private ItemStack antimatter$livingoffhand(ItemStack v) {
        if (Taint.on) {
            Taint.read(Site.LIVING_OFF_HAND, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getUseItem", at = @At("RETURN"))
    private ItemStack antimatter$livinguseitem(ItemStack v) {
        if (Taint.on) {
            Taint.read(Site.LIVING_USE_ITEM, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "isUsingItem", at = @At("RETURN"))
    private boolean antimatter$livingusing(boolean v) {
        if (Taint.on) {
            Taint.read(Site.LIVING_USING, (Object) this, null, v);
        }
        return v;
    }
}
