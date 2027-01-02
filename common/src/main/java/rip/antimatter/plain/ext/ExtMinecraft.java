package rip.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtMinecraft {
    private net.minecraft.client.Minecraft self() { return (net.minecraft.client.Minecraft) this; }
    default net.minecraft.client.color.item.ItemColors getItemColors() { return self().itemColors; }
    default net.minecraft.client.DeltaTracker getTimer() { return rip.antimatter.plain.FrameClock.INSTANCE; }
    default boolean isGameLoadFinished() { return rip.antimatter.plain.FrameClock.isLoaded(); }
}
