package net.neoforged.neoforge.event;

public class TagsUpdatedEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.core.RegistryAccess registryAccess;
    private final boolean clientPacket;
    public TagsUpdatedEvent(net.minecraft.core.RegistryAccess registryAccess, boolean clientPacket) { this.registryAccess = registryAccess; this.clientPacket = clientPacket; }
    public net.minecraft.core.RegistryAccess getRegistryAccess() { return registryAccess; }
    public boolean getClientPacket() { return clientPacket; }
}
