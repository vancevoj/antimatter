package net.minecraft.client.gui;

import net.minecraft.client.DeltaTracker;

import java.util.ArrayList;
import java.util.List;

/** Things drawn over the game's own interface, in order. Antimatter's own, with the outline of later versions. */
public class LayeredDraw {
    public interface Layer {
        void render(GuiGraphics g, DeltaTracker time);
    }

    private final List<Layer> layers = new ArrayList<>();

    public LayeredDraw add(Layer l) {
        layers.add(l);
        return this;
    }

    public void render(GuiGraphics g, DeltaTracker time) {
        for (int i = 0; i < layers.size(); i++) layers.get(i).render(g, time);
    }
}
