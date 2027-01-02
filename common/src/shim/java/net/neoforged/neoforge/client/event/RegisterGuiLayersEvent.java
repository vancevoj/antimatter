package net.neoforged.neoforge.client.event;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class RegisterGuiLayersEvent extends net.neoforged.bus.api.Event {
    private final Consumer<BiConsumer<GuiGraphics, DeltaTracker>> top;

    public RegisterGuiLayersEvent(Consumer<BiConsumer<GuiGraphics, DeltaTracker>> top) {
        this.top = top;
    }

    public void registerAboveAll(Identifier id, BiConsumer<GuiGraphics, DeltaTracker> layer) {
        top.accept(layer);
    }
}
