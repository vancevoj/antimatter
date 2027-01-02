package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.block.model.multipart.ConditionPropertyValue;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import com.google.common.base.Predicate;
import net.minecraft.block.state.*;

@Mixin(ConditionPropertyValue.class)
abstract class PropertiesOnce {
    @Unique private BlockStateContainer am$owner;
    @Unique private Predicate<IBlockState> am$condition;

    @Inject(method="getPredicate",at=@At("HEAD"),cancellable=true)
    private void am$existing(BlockStateContainer block,CallbackInfoReturnable<Predicate<IBlockState>> ci) {
        if (Feature.BOOT_MODEL_PREDICATES.on() && am$owner==block && am$condition!=null) ci.setReturnValue(am$condition);
    }
    @Inject(method="getPredicate",at=@At("RETURN"))
    private void am$remember(BlockStateContainer block,CallbackInfoReturnable<Predicate<IBlockState>> ci) {
        if (Feature.BOOT_MODEL_PREDICATES.on()) {
            am$owner=block;
            am$condition=ci.getReturnValue();
        }
    }
}
