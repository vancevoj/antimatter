package rip.antimatter.early;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.ItemStack;
import net.minecraft.util.NonNullList;

/** Prepare the first creative tab once at world entry. One consumer takes ownership of its list. */
public final class CreativeWarmup {
    private static Object owner;
    private static NonNullList<ItemStack> prepared;
    private static long expires;
    private CreativeWarmup() {}

    public static void enter(Minecraft mc) {
        if (owner != mc.world) clear();
        if (!Feature.PREWARM.on() || mc.world == null || mc.player == null || mc.playerController == null
                || !mc.playerController.isInCreativeMode() || owner == mc.world || mc.player.ticksExisted > 30) return;
        owner = mc.world;
        NonNullList<ItemStack> items = NonNullList.create();
        try {
            CreativeTabs.BUILDING_BLOCKS.displayAllRelevantItems(items);
            prepared = items;
            expires = System.nanoTime() + 10000000000L;
        } catch (RuntimeException | LinkageError unsupported) { prepared = null; }
    }

    public static void fill(CreativeTabs tab, NonNullList<ItemStack> destination) {
        NonNullList<ItemStack> items = prepared;
        prepared = null;
        if (items != null && Feature.PREWARM.on() && tab == CreativeTabs.BUILDING_BLOCKS
                && owner == Minecraft.getMinecraft().world && System.nanoTime() < expires) destination.addAll(items);
        else tab.displayAllRelevantItems(destination);
    }

    public static void clear() { owner = prepared = null; }
}
