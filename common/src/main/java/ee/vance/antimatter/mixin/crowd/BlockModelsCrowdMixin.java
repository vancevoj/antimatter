package ee.vance.antimatter.mixin.crowd;

import net.minecraft.client.renderer.block.BlockModelSet;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Models of blocks that entities carry, ride in or show are made when somebody first asks: any core of the crowd may. */
@Mixin(BlockModelSet.class)
abstract class BlockModelsCrowdMixin {
    @Shadow @Final @Mutable private Map<BlockState, BlockModel> blockModelByStateCache;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$shared(CallbackInfo ci) {
        blockModelByStateCache = new ConcurrentHashMap<>(blockModelByStateCache);
    }
}
