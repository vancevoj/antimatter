package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.Resting;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Iterator;
import java.util.List;

/** Item frames and block entities whose vertices are still on the graphics card are not read again (see {@link Resting}). */
// Asked before the crowd, so on the outside of its patch at the same place.
@Mixin(value = LevelExtractor.class, priority = 1100)
abstract class ExtractRestingMixin {
    @Shadow private ClientLevel level;

    @Inject(method = "extractVisibleEntities", at = @At("HEAD"))
    private void antimatter$begin(Camera camera, Frustum frustum, DeltaTracker delta, LevelRenderState state, CallbackInfo ci) {
        Resting.begin(state, state.cameraRenderState, level);
    }

    @Inject(method = "extractVisibleBlockEntities", at = @At("HEAD"))
    private void antimatter$blocks(Camera camera, float partial, LevelRenderState state, CallbackInfo ci) {
        Resting.blocks(partial);
    }

    @WrapOperation(method = "extractVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDDFJ)Z"))
    private boolean antimatter$frame(LevelExtractor self, Entity entity, Frustum frustum, double x, double y, double z, float partial, long fade, Operation<Boolean> game) {
        return !(entity instanceof ItemFrame f && Resting.frame(f, self, frustum, partial, fade)) && game.call(self, entity, frustum, x, y, z, partial, fade);
    }

    @WrapOperation(method = "extractVisibleBlockEntities", at = @At(value = "INVOKE", ordinal = 0, target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private Iterator<BlockEntity> antimatter$left(List<BlockEntity> all, Operation<Iterator<BlockEntity>> game, @Local SectionRenderDispatcher.RenderSection section) {
        return game.call(Resting.left(section, all));
    }

    @Inject(method = "extractVisibleBlockEntities", at = @At("RETURN"))
    private void antimatter$finish(Camera camera, float partial, LevelRenderState state, CallbackInfo ci) {
        Resting.finish(state);
    }

    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
    private void antimatter$touched(int x, int y, int z, boolean byPlayer, CallbackInfo ci) {
        Resting.touched(x, y, z);
    }
}
