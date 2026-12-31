package ee.vance.antimatter.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.Unseen;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Entities and block entities that nobody can see are left out before anything about them is read (see {@link Unseen}). */
@Mixin(LevelExtractor.class)
abstract class ExtractUnseenMixin {
    @Shadow @Final private LevelRenderer levelRenderer;

    @Inject(method = "extractVisibleEntities", at = @At("HEAD"))
    private void antimatter$look(Camera camera, Frustum frustum, DeltaTracker delta, LevelRenderState output, CallbackInfo ci) {
        Unseen.frame(output.cameraRenderState, levelRenderer, frustum);
    }

    /** Only here and in the crowd, not in the question itself: the view of hitboxes asks it too. */
    @ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDDFJ)Z"))
    private boolean antimatter$unseen(boolean visible, @Local Entity entity, @Local(ordinal = 0) float partial) {
        return visible && Unseen.left(entity, levelRenderer.entityRenderDispatcher(), partial) != Unseen.NOTHING;
    }

    @ModifyExpressionValue(method = "extractVisibleBlockEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionMesh;getRenderableBlockEntities()Ljava/util/List;"))
    private List<BlockEntity> antimatter$left(List<BlockEntity> all, @Local SectionRenderDispatcher.RenderSection section) {
        return Unseen.left(section, all, levelRenderer.blockEntityRenderDispatcher());
    }
}
