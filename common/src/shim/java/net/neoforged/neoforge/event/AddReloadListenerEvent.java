package net.neoforged.neoforge.event;

public class AddReloadListenerEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.server.ReloadableServerResources serverResources;
    private final java.util.List<net.minecraft.server.packs.resources.PreparableReloadListener> listeners;
    public AddReloadListenerEvent(net.minecraft.server.ReloadableServerResources serverResources, java.util.List<net.minecraft.server.packs.resources.PreparableReloadListener> listeners) { this.serverResources = serverResources; this.listeners = listeners; }
    public net.minecraft.server.ReloadableServerResources getServerResources() { return serverResources; }
    public java.util.List<net.minecraft.server.packs.resources.PreparableReloadListener> getListeners() { return listeners; }
    public void addListener(net.minecraft.server.packs.resources.PreparableReloadListener l) { listeners.add(l); }
}
