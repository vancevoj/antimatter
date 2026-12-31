package ee.vance.antimatter.mixin.clientindex;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.chunks.ClientIndex;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep every live chunk read and both coordinates. Only the two divisions inside the index change. */
@Mixin(targets = "net.minecraft.client.multiplayer.ClientChunkCache$Storage")
public abstract class ClientIndexMixin {
    @Shadow @Final private int viewRange;
    @Unique private int antimatter$width;
    @Unique private long antimatter$reciprocal;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$prepare(CallbackInfo ci) {
        if (!Feature.CLIENT_INDEX.on() || this.viewRange < 2) {
            return;
        }
        try {
            String who = ForeignPatches.touching("net.minecraft.client.multiplayer.ClientChunkCache$Storage", "getIndex");
            if (who != null) {
                Guard.disable(Feature.CLIENT_INDEX, "another mod changes chunk indexing (" + who + ")");
                return;
            }
            this.antimatter$reciprocal = ClientIndex.reciprocal(this.viewRange);
            this.antimatter$width = this.viewRange;
        } catch (Throwable t) {
            Guard.fail(Feature.CLIENT_INDEX, t);
        }
    }

    @WrapOperation(method = "getIndex(II)I", require = 0, at = @At(value = "INVOKE", target = "Ljava/lang/Math;floorMod(II)I"))
    private int antimatter$mod(int coordinate, int width, Operation<Integer> original) {
        if (width != this.antimatter$width || width < 2) {
            return original.call(coordinate, width);
        }
        return Feature.CLIENT_INDEX.on() ? ClientIndex.mod(coordinate, width, this.antimatter$reciprocal)
                : Math.floorMod(coordinate, width);
    }
}
