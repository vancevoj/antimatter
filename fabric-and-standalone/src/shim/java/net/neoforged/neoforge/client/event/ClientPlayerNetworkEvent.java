package net.neoforged.neoforge.client.event;

public abstract class ClientPlayerNetworkEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.client.multiplayer.MultiPlayerGameMode multiPlayerGameMode;
    private final net.minecraft.client.player.LocalPlayer player;
    private final net.minecraft.network.Connection connection;
    public ClientPlayerNetworkEvent(net.minecraft.client.multiplayer.MultiPlayerGameMode multiPlayerGameMode, net.minecraft.client.player.LocalPlayer player, net.minecraft.network.Connection connection) { this.multiPlayerGameMode = multiPlayerGameMode; this.player = player; this.connection = connection; }
    public net.minecraft.client.multiplayer.MultiPlayerGameMode getMultiPlayerGameMode() { return multiPlayerGameMode; }
    public net.minecraft.client.player.LocalPlayer getPlayer() { return player; }
    public net.minecraft.network.Connection getConnection() { return connection; }
    public static class LoggingIn extends ClientPlayerNetworkEvent {
        public LoggingIn(net.minecraft.client.multiplayer.MultiPlayerGameMode multiPlayerGameMode, net.minecraft.client.player.LocalPlayer player, net.minecraft.network.Connection connection) { super(multiPlayerGameMode, player, connection); }
    }
    public static class LoggingOut extends ClientPlayerNetworkEvent {
        public LoggingOut(net.minecraft.client.multiplayer.MultiPlayerGameMode multiPlayerGameMode, net.minecraft.client.player.LocalPlayer player, net.minecraft.network.Connection connection) { super(multiPlayerGameMode, player, connection); }
    }
}
