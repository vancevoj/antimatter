package net.neoforged.neoforge.client;

public final class ItemDecoratorHandler {
    private static final ItemDecoratorHandler NONE = new ItemDecoratorHandler();
    public static ItemDecoratorHandler of(net.minecraft.world.item.ItemStack s) { return NONE; }
}
