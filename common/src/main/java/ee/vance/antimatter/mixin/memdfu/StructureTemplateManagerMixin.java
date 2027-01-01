package ee.vance.antimatter.mixin.memdfu;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.DataFixer;
import ee.vance.antimatter.memory.DfuCache;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Structure files the template manager reads itself are upgraded once and the result is kept on disk (DfuCache).
 * The outer hook marks the tag it just parsed from the file (nobody else holds it); the inner one serves only that tag.
 */
@Mixin(StructureTemplateManager.class)
public abstract class StructureTemplateManagerMixin {
    @WrapOperation(method = "readStructure(Ljava/io/InputStream;)Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;readStructure(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;"))
    private StructureTemplate antimatter$fromFile(StructureTemplateManager self, CompoundTag tag, Operation<StructureTemplate> op) {
        DfuCache.enterFile(tag);
        try {
            return op.call(self, tag);
        } finally {
            DfuCache.exitFile();
        }
    }

    @WrapOperation(method = "readStructure(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/datafix/DataFixTypes;updateToCurrentVersion(Lcom/mojang/datafixers/DataFixer;Lnet/minecraft/nbt/CompoundTag;I)Lnet/minecraft/nbt/CompoundTag;"))
    private CompoundTag antimatter$upgrade(DataFixTypes type, DataFixer fixer, CompoundTag tag, int version, Operation<CompoundTag> op) {
        if (type != DataFixTypes.STRUCTURE || !DfuCache.fromFile(tag)) {
            return op.call(type, fixer, tag, version);
        }
        return DfuCache.upgrade(fixer, tag, version, () -> op.call(type, fixer, tag, version));
    }
}
