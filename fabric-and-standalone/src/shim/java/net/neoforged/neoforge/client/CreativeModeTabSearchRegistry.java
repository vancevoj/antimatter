package net.neoforged.neoforge.client;

public final class CreativeModeTabSearchRegistry {
    public static net.minecraft.client.multiplayer.SessionSearchTrees.Key getNameSearchKey(net.minecraft.world.item.CreativeModeTab t) { return net.minecraft.client.multiplayer.SessionSearchTrees.CREATIVE_NAMES; }
    public static net.minecraft.client.multiplayer.SessionSearchTrees.Key getTagSearchKey(net.minecraft.world.item.CreativeModeTab t) { return net.minecraft.client.multiplayer.SessionSearchTrees.CREATIVE_TAGS; }
    private CreativeModeTabSearchRegistry() { }
}
