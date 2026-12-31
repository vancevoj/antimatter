package ee.vance.antimatter.mixin.templatecache;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.DataFixer;
import ee.vance.antimatter.join.TemplateCache;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Structure templates from older game versions: the proven upgraded copy instead of running DataFixerUpper again. */
@Mixin(StructureTemplateManager.class)
public abstract class StructureTemplateManagerMixin {
    @WrapOperation(method = "readStructure(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/datafix/DataFixTypes;updateToCurrentVersion(Lcom/mojang/datafixers/DataFixer;Lnet/minecraft/nbt/CompoundTag;I)Lnet/minecraft/nbt/CompoundTag;"))
    private CompoundTag antimatter$cached(DataFixTypes type, DataFixer fixer, CompoundTag tag, int version, Operation<CompoundTag> op) {
        return TemplateCache.upgrade(tag, version, () -> op.call(type, fixer, tag, version));
    }
}
