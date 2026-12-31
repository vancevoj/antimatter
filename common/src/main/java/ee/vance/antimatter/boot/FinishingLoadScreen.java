package ee.vance.antimatter.boot;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Shown when something needs the part of the first load that is still running; continues by itself. */
public final class FinishingLoadScreen extends Screen {
    private final Screen parent;
    private final Runnable then;
    private boolean fired;

    public FinishingLoadScreen(Screen parent, Runnable then) {
        super(Component.translatable("antimatter.boot.finishing"));
        this.parent = parent;
        this.then = then;
        Deferred.needed("a screen that needs it");
    }

    @Override
    public void tick() {
        if (!fired && !Deferred.pending()) {
            fired = true;
            then.run();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(this.font, this.title, this.width / 2, this.height / 2 - 14, 0xFFFFFF);
        LoadBar.drawCentered(g, this.width / 2, this.height / 2 + 2, 160);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
