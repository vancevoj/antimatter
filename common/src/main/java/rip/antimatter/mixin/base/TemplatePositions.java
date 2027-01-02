package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.gen.structure.template.Template.BlockInfo;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.util.math.BlockPos;

@Mixin(BlockInfo.class)
abstract class TemplatePositions {
    @Shadow @Mutable @Final public BlockPos pos;
    @Inject(method="<init>",at=@At("RETURN"))
    private void am$share(CallbackInfo ci) {
        if (Feature.MEM_TEMPLATES.on()) pos=rip.antimatter.memory.TemplatePos.of(pos);
    }
}
