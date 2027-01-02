package net.neoforged.neoforge.server;

public final class ServerLifecycleHooks {
    public static volatile net.minecraft.server.MinecraftServer current;
    public static net.minecraft.server.MinecraftServer getCurrentServer() { return current; }
    private ServerLifecycleHooks() { }
}
