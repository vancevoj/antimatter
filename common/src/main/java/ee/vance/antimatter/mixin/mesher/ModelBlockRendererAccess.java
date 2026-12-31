package ee.vance.antimatter.mixin.mesher;

import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ModelBlockRenderer.class)
public interface ModelBlockRendererAccess {
    @Accessor("blockColors")
    BlockColors antimatter$blockColors();

    /** Vanilla's own quad output, for when other mods hook it (their hooks run as usual). */
    @Invoker("putQuadData")
    void antimatter$putQuadData(net.minecraft.world.level.BlockAndTintGetter level, net.minecraft.world.level.block.state.BlockState state,
                                net.minecraft.core.BlockPos pos, com.mojang.blaze3d.vertex.VertexConsumer consumer,
                                com.mojang.blaze3d.vertex.PoseStack.Pose pose, net.minecraft.client.renderer.block.model.BakedQuad quad,
                                float brightness0, float brightness1, float brightness2, float brightness3,
                                int lightmap0, int lightmap1, int lightmap2, int lightmap3, int packedOverlay);
}
