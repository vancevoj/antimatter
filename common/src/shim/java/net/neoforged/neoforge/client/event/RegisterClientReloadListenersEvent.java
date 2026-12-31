package net.neoforged.neoforge.client.event;

public final class RegisterClientReloadListenersEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.server.packs.resources.ReloadableResourceManager manager;
    public RegisterClientReloadListenersEvent(net.minecraft.server.packs.resources.ReloadableResourceManager manager) { this.manager = manager; }
    public void registerReloadListener(net.minecraft.server.packs.resources.PreparableReloadListener l) { manager.registerReloadListener(l); }
}
