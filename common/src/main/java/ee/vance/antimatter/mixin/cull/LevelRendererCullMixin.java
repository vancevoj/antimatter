package ee.vance.antimatter.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.cull.EntityCull;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Main world pass only: after vanilla's own distance and frustum test says draw, an entity whose sections the
 * terrain pass does not draw this frame is skipped (see {@link EntityCull} for what always draws).
 *
 * <p>The tests take vanilla's answer as a value and the entity from the loop's local: nothing is allocated per entity
 * (a wrapped call boxed the camera coordinates and built an argument array and a wrapper for every entity of every
 * frame, 7 MB/s on the render thread of a weak computer). The dispatchers are the ones vanilla calls.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererCullMixin {
    @Shadow @Final private EntityRenderDispatcher entityRenderDispatcher;
    @Shadow @Final private BlockEntityRenderDispatcher blockEntityRenderDispatcher;

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void antimatter$cullFrame(CallbackInfo ci) {
        EntityCull.newPass();
    }

    @Inject(method = "applyFrustum", at = @At("HEAD"))
    private void antimatter$cullRefill(CallbackInfo ci) {
        ee.vance.antimatter.frame.VisibleSections.refilled();
    }

    /** Evidence that vanilla's own section layers draw the terrain this pass (a replaced terrain path skips them). */
    @Inject(method = "renderSectionLayer", at = @At("HEAD"))
    private void antimatter$cullTerrainSeen(CallbackInfo ci) {
        EntityCull.terrainDrawn();
    }

    /** Block entities in drawn sections: NeoForge's per block entity frustum test, then the terrain layer proof. */
    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;isBlockEntityRendererVisible(Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/client/renderer/culling/Frustum;)Z"), require = 0)
    private boolean antimatter$cullBlockEntity(boolean draw, @Local BlockEntity be) {
        if (draw && Feature.ENTITY_CULL.on() && EntityCull.blockEntityHidden((LevelRenderer) (Object) this, blockEntityRenderDispatcher, be)) {
            return false;
        }
        return draw;
    }

    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
    private boolean antimatter$cullEntity(boolean draw, @Local Entity entity) {
        if (draw && Feature.ENTITY_CULL.on() && EntityCull.hidden((LevelRenderer) (Object) this, entityRenderDispatcher, entity)) {
            return false;
        }
        return draw;
    }
}
