package ee.vance.antimatter.mixin.leaves;

import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** What builds the land is told once, when it is made. */
@Mixin(LevelRenderer.class)
abstract class LeafCompilerMixin {
    @ModifyArg(method = "invalidateCompiledGeometry", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionCompiler;<init>(ZZLnet/minecraft/client/renderer/block/BlockStateModelSet;Lnet/minecraft/client/renderer/block/FluidStateModelSet;Lnet/minecraft/client/color/block/BlockColors;)V"), index = 1)
    private boolean antimatter$seeThrough(boolean game) {
        return LeafCulling.seeThrough(game);
    }
}
