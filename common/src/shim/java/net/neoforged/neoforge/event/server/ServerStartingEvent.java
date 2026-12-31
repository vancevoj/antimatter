package net.neoforged.neoforge.event.server;

public class ServerStartingEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.server.MinecraftServer server;
    public ServerStartingEvent(net.minecraft.server.MinecraftServer server) { this.server = server; }
    public net.minecraft.server.MinecraftServer getServer() { return server; }
}
