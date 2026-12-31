package ee.vance.antimatter.plain.ext;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;

/** What later versions ask a model and Forge's interface does not have in that shape. */
public interface ExtBakedModel {
    default TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType type) {
        return ((BakedModel) this).useAmbientOcclusion(state, type) ? TriState.DEFAULT : TriState.FALSE;
    }
}
