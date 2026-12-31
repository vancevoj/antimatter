package ee.vance.antimatter.mixin.dirtymesh;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.terrain.DirtyMesh;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ViewArea uses floorMod on all three axes. Check the resulting slot before marking it dirty. */
@Mixin(ViewArea.class)
abstract class ViewAreaDirtyMixin {
    @Shadow @Final protected LevelRenderer levelRenderer;
    @Shadow @Final protected Level level;

    @WrapWithCondition(method = "setDirty", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;setDirty(Z)V"))
    private boolean antimatter$ownsSection(RenderSection section, boolean player,
                                           @Local(argsOnly = true, ordinal = 0) int x,
                                           @Local(argsOnly = true, ordinal = 1) int y,
                                           @Local(argsOnly = true, ordinal = 2) int z) {
        try {
            return DirtyMesh.shouldMark(levelRenderer, this, level, section, x, y, z);
        } catch (Throwable t) {
            Guard.fail(Feature.DIRTY_MESH, t);
            return true;
        }
    }
}
