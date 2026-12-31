package ee.vance.antimatter.mixin.crowd;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(BlockEntityRenderDispatcher.class)
public interface BlockDispatcherCrowdAccess {
    @Accessor("renderers") void antimatter$renderers(Map<BlockEntityType<?>, BlockEntityRenderer<?>> all);
}
