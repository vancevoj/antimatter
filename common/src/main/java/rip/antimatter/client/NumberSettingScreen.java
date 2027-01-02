package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.core.Config;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** A text field keeps the full precision of large ranges such as 0 to 1,000,000 MB. */
final class NumberSettingScreen extends Screen implements GlowUi.Room {
    private final Screen parent;
    private final Config.Tuning tuning;
    private EditBox field;
    private Button save;

    NumberSettingScreen(Screen parent, String label, Config.Tuning tuning) {
        super(Component.literal(Say.t(label)));
        this.parent = parent;
        this.tuning = tuning;
    }

    @Override
    protected void init() {
        int cx = width / 2, y = height / 2 - 11;
        String current = field == null ? Config.fileValue(tuning) : field.getValue();
        field = addRenderableWidget(new EditBox(font, cx - 100, y, 100, 20, title));
        field.setMaxLength(10);
        field.setTooltip(Tooltip.create(Component.literal(Say.t(SettingsScreen.help(tuning.key(), tuning.help())))));
        addRenderableWidget(Button.builder(Component.literal(Say.t("Default {}", tuning.initial())), b -> field.setValue(tuning.initial()))
                .bounds(cx + 6, y, 94, 20).build());
        save = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> save()).bounds(cx - 100, y + 30, 97, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(cx + 3, y + 30, 97, 20).build());
        field.setResponder(s -> save.active = tuning.accepts(s));
        field.setValue(current);
        setInitialFocus(field);
    }

    private void save() {
        if (tuning.accepts(field.getValue())) {
            Config.set(tuning.key(), Integer.toString(Integer.parseInt(field.getValue())));
            onClose();
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (field.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            save();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int cx = width / 2, y = field.getY();
        g.drawCenteredString(font, title, cx, y - 40, 0xFFFFFF);
        g.drawCenteredString(font, Say.t("Enter {} to {}", tuning.min(), tuning.max()) + "   /   " + Say.t("Restart to apply"), cx, y - 20,
                save.active ? 0xD0D0D0 : 0xFFAD90);
    }
}
