package net.neoforged.neoforge.client.event;

import net.minecraft.client.KeyMapping;
import net.neoforged.bus.api.Event;

import java.util.ArrayList;
import java.util.List;

public final class RegisterKeyMappingsEvent extends Event {
    public final List<KeyMapping> added = new ArrayList<>();
    public void register(KeyMapping k) { added.add(k); }
}
