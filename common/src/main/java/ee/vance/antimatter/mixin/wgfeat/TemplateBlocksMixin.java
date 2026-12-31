package ee.vance.antimatter.mixin.wgfeat;

import ee.vance.antimatter.worldgen.SharedTable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/**
 * Every building of the game is one template for all chunks, and it looks up its special blocks in a table that fills
 * itself on first use. Two structures placed at the same moment broke that table, which ended the world with a
 * ConcurrentModificationException. NeoForge and later versions of the game have a table for several threads there.
 */
@Mixin(StructureTemplate.Palette.class)
public abstract class TemplateBlocksMixin {
    @Shadow @Final @Mutable private Map<Block, List<StructureTemplate.StructureBlockInfo>> cache;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$shared(CallbackInfo ci) {
        cache = SharedTable.of(cache);
    }
}
