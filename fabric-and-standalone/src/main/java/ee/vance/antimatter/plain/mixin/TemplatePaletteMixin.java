package ee.vance.antimatter.plain.mixin;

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
import java.util.concurrent.ConcurrentHashMap;

/** Structure pieces of several chunks can ask the same template at once, and Minecraft remembers its answers in a plain map. */
@Mixin(StructureTemplate.Palette.class)
abstract class TemplatePaletteMixin {
    @Shadow @Final @Mutable private Map<Block, List<StructureTemplate.StructureBlockInfo>> cache;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$shared(List<StructureTemplate.StructureBlockInfo> blocks, CallbackInfo ci) {
        cache = new ConcurrentHashMap<>();
    }
}
