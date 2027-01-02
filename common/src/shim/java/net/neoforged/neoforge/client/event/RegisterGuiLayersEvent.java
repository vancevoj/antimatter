package net.neoforged.neoforge.client.event;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class RegisterGuiLayersEvent extends net.neoforged.bus.api.Event {
    private final Consumer<BiConsumer<GuiGraphicsExtractor, DeltaTracker>> top;

    public RegisterGuiLayersEvent(Consumer<BiConsumer<GuiGraphicsExtractor, DeltaTracker>> top) {
        this.top = top;
    }

    public void registerAboveAll(Identifier id, BiConsumer<GuiGraphicsExtractor, DeltaTracker> layer) {
        top.accept(layer);
    }
}
