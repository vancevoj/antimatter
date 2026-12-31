package net.neoforged.neoforge.client.event;

public final class RegisterGuiLayersEvent extends net.neoforged.bus.api.Event {
    private final java.util.function.Consumer<net.minecraft.client.gui.LayeredDraw.Layer> top;
    public RegisterGuiLayersEvent(java.util.function.Consumer<net.minecraft.client.gui.LayeredDraw.Layer> top) { this.top = top; }
    public void registerAboveAll(net.minecraft.resources.ResourceLocation id, net.minecraft.client.gui.LayeredDraw.Layer layer) { top.accept(layer); }
}
