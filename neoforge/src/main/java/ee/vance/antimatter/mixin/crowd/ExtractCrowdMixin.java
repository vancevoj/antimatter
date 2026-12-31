package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.Crowd;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The visible entities and block entities go to the crowd instead of being read one by one. After the patches of other mods, so that the question below includes what they add to it. */
@Mixin(value = LevelExtractor.class, priority = 3000)
public abstract class ExtractCrowdMixin {
    @Inject(method = "extractVisibleEntities", at = @At("HEAD"))
    private void antimatter$begin(Camera camera, Frustum frustum, DeltaTracker delta, LevelRenderState output, CallbackInfo ci) {
        Crowd.frame(output, (LevelExtractor) (Object) this, camera, frustum);
    }

    @WrapOperation(method = "extractVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDDFJ)Z"))
    private boolean antimatter$take(LevelExtractor self, Entity entity, Frustum frustum, double x, double y, double z, float partial, long fade, Operation<Boolean> original) {
        boolean asked = Crowd.askFirst();
        if (asked && !original.call(self, entity, frustum, x, y, z, partial, fade)) return false;
        if (Crowd.take(entity, partial, fade, asked)) return false;
        // the wrapped call packs its eight arguments into objects, for every entity in the world in every frame: only where another mod may want them
        return asked || (ee.vance.antimatter.core.Solo.alone() ? self.isEntityVisible(entity, frustum, x, y, z, partial, fade) : original.call(self, entity, frustum, x, y, z, partial, fade));
    }

    @Inject(method = "extractVisibleEntities", at = @At("RETURN"))
    private void antimatter$count(Camera camera, Frustum frustum, DeltaTracker delta, LevelRenderState output, CallbackInfo ci) {
        output.lastEntityRenderStateCount += Crowd.others();
    }

    @WrapOperation(method = "extractVisibleBlockEntities", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;ZLnet/minecraft/client/renderer/culling/Frustum;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;"))
    private BlockEntityRenderState antimatter$takeBlock(BlockEntityRenderDispatcher self, BlockEntity e, float partial, ModelFeatureRenderer.CrumblingOverlay breaking, boolean global, Frustum view, Operation<BlockEntityRenderState> original) {
        return breaking == null && Crowd.takeBlock(e, partial) ? null : original.call(self, e, partial, breaking, global, view);
    }

    @Inject(method = "extractVisibleBlockEntities", at = @At("RETURN"))
    private void antimatter$collected(CallbackInfo ci) {
        Crowd.collected();
    }
}
