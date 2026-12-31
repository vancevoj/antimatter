package net.neoforged.neoforge.client.event;

public final class AddSectionGeometryEvent extends net.neoforged.bus.api.Event {
    /** Nothing adds geometry without a mod loader: the lists of these are always empty. */
    public interface AdditionalSectionRenderer { }
}
