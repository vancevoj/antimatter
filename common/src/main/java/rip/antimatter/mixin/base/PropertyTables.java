package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.block.properties.IProperty;
import rip.antimatter.early.StateIndex;

@Mixin(targets="net.minecraft.block.state.BlockStateContainer$StateImplementation")
abstract class PropertyTables {
    @Unique private StateIndex am$index;
    @Unique private int am$position;

    @Inject(method="buildPropertyValueTable",at=@At("HEAD"),cancellable=true)
    private void am$build(java.util.Map<?,? extends IBlockState> map,CallbackInfo ci) {
        if (!Feature.MEM_STATES.on()) return;
        if (am$index!=null) throw new IllegalStateException();
        StateIndex table=StateIndex.create(map);
        if (table==null) return;
        IBlockState state=(IBlockState)(Object)this;
        int position=table.index(state);
        if (position<0 || table.states[position]!=state) return;
        am$index=table; am$position=position;
        ci.cancel();
    }

    @Inject(method="withProperty",at=@At("HEAD"),cancellable=true)
    private void am$change(IProperty<?> property,Comparable<?> value,CallbackInfoReturnable<IBlockState> ci) {
        if (am$index!=null) ci.setReturnValue(am$index.change(am$position,property,value));
    }
}
