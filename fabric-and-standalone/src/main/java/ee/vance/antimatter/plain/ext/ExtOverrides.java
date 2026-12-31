package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtOverrides {
    default com.google.common.collect.ImmutableList<net.minecraft.client.renderer.block.model.ItemOverrides.BakedOverride> getOverrides() {
        return com.google.common.collect.ImmutableList.copyOf(((net.minecraft.client.renderer.block.model.ItemOverrides) this).overrides);
    }
}
