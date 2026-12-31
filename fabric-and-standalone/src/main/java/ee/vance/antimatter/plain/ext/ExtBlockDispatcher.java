package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtBlockDispatcher {
    default void renderBatched(net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.BlockPos pos, net.minecraft.world.level.BlockAndTintGetter level, com.mojang.blaze3d.vertex.PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer out, boolean checkSides, net.minecraft.util.RandomSource random, net.neoforged.neoforge.client.model.data.ModelData data, net.minecraft.client.renderer.RenderType type) {
        ((net.minecraft.client.renderer.block.BlockRenderDispatcher) this).renderBatched(state, pos, level, pose, out, checkSides, random);
    }
}
