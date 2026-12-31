package net.neoforged.neoforge.event.tick;

public abstract class ServerTickEvent extends net.neoforged.bus.api.Event {
    private final java.util.function.BooleanSupplier hasTime;
    private final net.minecraft.server.MinecraftServer server;
    public ServerTickEvent(java.util.function.BooleanSupplier hasTime, net.minecraft.server.MinecraftServer server) { this.hasTime = hasTime; this.server = server; }
    public java.util.function.BooleanSupplier getHasTime() { return hasTime; }
    public net.minecraft.server.MinecraftServer getServer() { return server; }
    public static class Pre extends ServerTickEvent {
        public Pre(java.util.function.BooleanSupplier hasTime, net.minecraft.server.MinecraftServer server) { super(hasTime, server); }
    }
    public static class Post extends ServerTickEvent {
        public Post(java.util.function.BooleanSupplier hasTime, net.minecraft.server.MinecraftServer server) { super(hasTime, server); }
    }
}
