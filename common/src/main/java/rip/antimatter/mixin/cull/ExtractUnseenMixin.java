package rip.antimatter.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rip.antimatter.modern.Unseen;

import java.util.List;

/** Entities and block entities nobody can see are not read, and so not drawn. */
@Mixin(LevelRenderer.class)
abstract class ExtractUnseenMixin {
    @Inject(method = "extractVisibleEntities", at = @At("HEAD"))
    private void antimatter$look(Camera camera, Frustum frustum, DeltaTracker delta, LevelRenderState output, CallbackInfo ci) {
        Unseen.frame(camera, (LevelRenderer) (Object) this, frustum);
    }

    @ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiledAndVisible(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean antimatter$unseen(boolean visible, @Local Entity entity) {
        return visible && Unseen.left(entity, ((LevelRenderer) (Object) this).entityRenderDispatcher) != Unseen.NOTHING;
    }

    @ModifyExpressionValue(method = "extractVisibleBlockEntities*", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionMesh;getRenderableBlockEntities()Ljava/util/List;"))
    private List<BlockEntity> antimatter$left(List<BlockEntity> all, @Local SectionRenderDispatcher.RenderSection section) {
        return Unseen.left(section, all, ((LevelRenderer) (Object) this).blockEntityRenderDispatcher);
    }
}
