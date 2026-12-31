package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtMultiPart {
    /** Which parts of the model are active for this state. */
    default java.util.BitSet getSelectors(net.minecraft.world.level.block.state.BlockState state) {
        var list = ((net.minecraft.client.resources.model.MultiPartBakedModel) this).selectors;
        java.util.BitSet on = new java.util.BitSet();
        for (int i = 0; i < list.size(); i++) if (list.get(i).getLeft().test(state)) on.set(i);
        return on;
    }
}
