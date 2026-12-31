package ee.vance.antimatter.mixin.dirtymesh;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.terrain.DirtyMesh;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererDirtyMixin implements DirtyMesh.Target {
    @Shadow private ViewArea viewArea;
    @Shadow private ClientLevel level;
    @Shadow public abstract void setSectionDirty(int x, int y, int z);
    @Shadow private void setSectionDirty(int x, int y, int z, boolean player) {
        throw new AssertionError();
    }

    @Override
    public void antimatter$invalidate(int x, int y, int z, boolean player, boolean range) {
        if (range) setSectionDirty(x, y, z);
        else setSectionDirty(x, y, z, player);
    }

    @Inject(method = "setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$dirtyBlock(BlockPos pos, boolean player, CallbackInfo ci) {
        try {
            if (!DirtyMesh.compact(this, viewArea, level)
                    || pos.getClass() != BlockPos.class && pos.getClass() != BlockPos.MutableBlockPos.class) return;
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            if (DirtyMesh.mark(this, x, y, z, x, y, z, player, false)) ci.cancel();
        } catch (Throwable t) {
            Guard.fail(Feature.DIRTY_MESH, t);
        }
    }

    @Inject(method = "setBlocksDirty(IIIIII)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$dirtyRange(int x0, int y0, int z0, int x1, int y1, int z1, CallbackInfo ci) {
        try {
            if (DirtyMesh.compact(this, viewArea, level)
                    && DirtyMesh.mark(this, x0, y0, z0, x1, y1, z1, false, true)) ci.cancel();
        } catch (Throwable t) {
            Guard.fail(Feature.DIRTY_MESH, t);
        }
    }
}
