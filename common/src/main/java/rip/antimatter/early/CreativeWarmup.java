package rip.antimatter.early;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.ItemStack;
import java.util.List;

/** Prepare the first creative tab once at world entry. One consumer takes ownership of its list. */
public final class CreativeWarmup {
    private static Object owner;
    private static List<ItemStack> prepared;
    private static long expires;
    private CreativeWarmup() {}

    public static void enter(Minecraft mc) {
        if (owner != mc.theWorld) clear();
        if (!Feature.PREWARM.on() || mc.theWorld == null || mc.thePlayer == null || mc.playerController == null
                || !mc.playerController.isInCreativeMode() || owner == mc.theWorld || mc.thePlayer.ticksExisted > 30) return;
        owner = mc.theWorld;
        List<ItemStack> items = new java.util.ArrayList<>();
        try {
            CreativeTabs.tabBlock.displayAllReleventItems(items);
            prepared = items;
            expires = System.nanoTime() + 10000000000L;
        } catch (RuntimeException | LinkageError unsupported) { prepared = null; }
    }

    public static void fill(CreativeTabs tab, List<ItemStack> destination) {
        List<ItemStack> items = prepared;
        prepared = null;
        if (items != null && Feature.PREWARM.on() && tab == CreativeTabs.tabBlock
                && owner == Minecraft.getMinecraft().theWorld && System.nanoTime() < expires) destination.addAll(items);
        else tab.displayAllReleventItems(destination);
    }

    public static void clear() { owner = prepared = null; }
}
