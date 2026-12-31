package ee.vance.antimatter.mixin.mesher;

import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(SectionCompiler.class)
public interface SectionCompilerAccess {
    @Accessor("blockRenderer")
    BlockRenderDispatcher antimatter$blockRenderer();

    @Accessor("blockEntityRenderer")
    BlockEntityRenderDispatcher antimatter$blockEntityRenderer();

    /** Vanilla's own method, so mods that hook it (Flywheel skips block entities it draws itself) keep working. */
    @Invoker("handleBlockEntity")
    void antimatter$handleBlockEntity(SectionCompiler.Results results, net.minecraft.world.level.block.entity.BlockEntity blockEntity);
}
