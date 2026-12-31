package ee.vance.antimatter.plain;

import net.minecraft.client.gui.components.AbstractWidget;

import net.minecraft.client.gui.layouts.LayoutElement;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A row or a column of widgets. The settings header uses it here as it uses the game's own layouts in later versions. */
public final class Line {
    private final boolean across;
    private final List<Object> parts = new ArrayList<>();
    private int gap;

    private Line(boolean across) { this.across = across; }

    public static Line horizontal() { return new Line(true); }
    public static Line vertical() { return new Line(false); }
    public Line spacing(int pixels) { gap = pixels; return this; }

    /** A layout element, including an empty spacer, or another line. */
    public <T> T addChild(T part) {
        parts.add(part);
        return part;
    }

    public int width() { return size(true); }
    public int height() { return size(false); }

    private int size(boolean wide) {
        int sum = 0, most = 0;
        for (Object p : parts) {
            int s = p instanceof Line l ? l.size(wide) : wide ? ((LayoutElement) p).getWidth() : ((LayoutElement) p).getHeight();
            sum += s;
            most = Math.max(most, s);
        }
        return wide == across ? sum + gap * Math.max(0, parts.size() - 1) : most;
    }

    public void place(int x, int y) {
        for (Object p : parts) {
            if (p instanceof Line l) l.place(x, y);
            else ((LayoutElement) p).setPosition(x, y);
            if (across) x += gap + (p instanceof Line l ? l.width() : ((LayoutElement) p).getWidth());
            else y += gap + (p instanceof Line l ? l.height() : ((LayoutElement) p).getHeight());
        }
    }

    public void each(Consumer<AbstractWidget> visitor) {
        for (Object p : parts) if (p instanceof Line l) l.each(visitor); else ((LayoutElement) p).visitWidgets(visitor);
    }
}
