package net.neoforged.neoforge.client;

/** Item layers only other mods use: they stand for no layer here. */
public enum NeoForgeRenderTypes {
    ITEM_LAYERED_SOLID, ITEM_LAYERED_CUTOUT, ITEM_LAYERED_CUTOUT_MIPPED, ITEM_LAYERED_TRANSLUCENT, ITEM_UNSORTED_TRANSLUCENT, ITEM_UNLIT_TRANSLUCENT, ITEM_UNSORTED_UNLIT_TRANSLUCENT;
    public net.minecraft.client.renderer.RenderType get() { return null; }
}
