package ee.vance.antimatter.mixin.memtemplates;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.TemplatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Blocks of a loading template get the shared BlockPos for their position (TemplatePos). */
@Mixin(StructureTemplate.class)
public abstract class StructureTemplateMixin {
    @WrapOperation(method = "lambda$loadPalette$0", at = @At(value = "NEW", target = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate$StructureBlockInfo;"))
    private static StructureTemplate.StructureBlockInfo antimatter$sharePos(BlockPos pos, BlockState state, CompoundTag nbt, Operation<StructureTemplate.StructureBlockInfo> op) {
        BlockPos p = pos;
        if (Feature.MEM_TEMPLATES.on()) {
            try {
                p = TemplatePos.of(pos);
            } catch (Throwable t) {
                Guard.fail(Feature.MEM_TEMPLATES, t);
                p = pos;
            }
        }
        return op.call(p, state, nbt);
    }
}
