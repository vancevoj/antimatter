package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.core.Config;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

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
        addRenderableWidget(Button.builder(Component.literal(Say.t("Default {}", tuning.initial())), b -> field.setValue(tuning.initial())).bounds(cx + 6, y, 94, 20).build());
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
    public boolean keyPressed(KeyEvent event) {
        if (field.isFocused() && event.isConfirmation()) {
            save();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
        super.extractRenderState(g, mx, my, partial);
        int cx = width / 2, y = field.getY();
        g.centeredText(font, title, cx, y - 40, 0xFFFFFFFF);
        g.centeredText(font, Say.t("Enter {} to {}", tuning.min(), tuning.max()) + "   /   " + Say.t("Restart to apply"), cx, y - 20, save.active ? 0xFFD0D0D0 : 0xFFFFAD90);
    }
}
