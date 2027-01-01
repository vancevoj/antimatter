package ee.vance.antimatter.plain;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;

import java.util.List;
import java.util.Map;

/** The game's list of options, which here can also hold a row of any two widgets. */
public class WidgetList extends OptionsList {
    /** Room above the list for the title, the search field and the tabs, and below it for two buttons. */
    public static final int HEADER = 51, FOOTER = 33;

    public WidgetList(Minecraft mc, int width, OptionsSubScreen screen) {
        super(mc, width, screen.height, HEADER, screen.height - FOOTER, 25);
    }

    /** Keep drawing and hit testing on the same edge, ten pixels past the rows. */
    @Override
    protected int getScrollbarPosition() {
        return width / 2 + 165;
    }

    public int getHeight() { return y1 - y0; }
    public int getY() { return y0; }

    protected void addWidgets(List<AbstractWidget> group) {
        addEntry(new Row(group));
    }

    public void addSmall(AbstractWidget left, AbstractWidget right) {
        addEntry(new Row(right == null ? List.of(left) : List.of(left, right)));
    }

    /** Sliders of this version apply their value while they are dragged. */
    public void applyUnsavedChanges() { }

    /** A widget can move between rows and columns, so every row places its own before it is drawn. */
    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        for (Entry row : children()) {
            int x = width / 2 - 155;
            for (GuiEventListener field : row.children()) {
                if (field instanceof AbstractWidget w) w.setX(x);
                x += 160;
            }
        }
        boolean glow = GlowUi.on();
        setRenderBackground(!glow);
        setRenderTopAndBottom(!glow);
        super.render(g, mouseX, mouseY, partialTick);
        if (glow) {
            GlowUi.rule(g, 0, y0 - 1, width);
            GlowUi.rule(g, 0, y1, width);
        }
    }

    private static final class Row extends OptionsList.Entry {
        private final List<AbstractWidget> fields;

        Row(List<AbstractWidget> fields) {
            super(Map.of());
            this.fields = fields;
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovered, float partialTick) {
            for (AbstractWidget w : fields) {
                w.setY(top);
                w.render(g, mouseX, mouseY, partialTick);
            }
        }

        @Override public List<? extends GuiEventListener> children() { return fields; }
        @Override public List<? extends NarratableEntry> narratables() { return fields; }
    }
}
