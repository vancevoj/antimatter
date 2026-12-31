package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtRegion {
    default net.neoforged.neoforge.client.model.data.ModelData getModelData(net.minecraft.core.BlockPos pos) { return net.neoforged.neoforge.client.model.data.ModelData.EMPTY; }
}
