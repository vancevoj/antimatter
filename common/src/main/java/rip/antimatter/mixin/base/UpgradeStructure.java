package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.gen.structure.template.TemplateManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.util.datafix.*;
import net.minecraft.nbt.NBTTagCompound;

@Mixin(TemplateManager.class)
abstract class UpgradeStructure {
    @Redirect(method="readTemplateFromStream",at=@At(value="INVOKE",target="Lnet/minecraft/util/datafix/DataFixer;process(Lnet/minecraft/util/datafix/IFixType;Lnet/minecraft/nbt/NBTTagCompound;)Lnet/minecraft/nbt/NBTTagCompound;"),require=0)
    private NBTTagCompound am$upgrade(DataFixer fixer, IFixType kind, NBTTagCompound tag) {
        return rip.antimatter.join.TemplateCache.upgrade(tag,tag.getInteger("DataVersion"),()->fixer.process(kind,tag));
    }
}
