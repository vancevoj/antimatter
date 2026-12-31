package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtMinecraft {
    default net.minecraft.client.color.item.ItemColors getItemColors() { return ((net.minecraft.client.Minecraft) this).itemColors; }
}
