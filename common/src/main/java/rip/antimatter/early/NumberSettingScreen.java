package rip.antimatter.early;

import rip.antimatter.core.Config;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

final class NumberSettingScreen extends PanelScreen {
    private final Config.Limit limit;
    private String value;
    private boolean selected = true;

    NumberSettingScreen(GuiScreen parent, Config.Limit limit) {
        super(parent);
        this.limit = limit;
        value = Integer.toString(Config.number(limit.key));
    }

    private boolean valid() {
        try {
            int n = Integer.parseInt(value);
            return n >= limit.min && n <= limit.max;
        } catch (NumberFormatException bad) { return false; }
    }

    @Override protected void paint() {
        int x = width / 2, y = height / 2 - 11;
        Glow.title(pen, VanillaTitle.setting(limit.key), x - 110, y - 26, 220, 20, false);
        Glow.field(pen, state("field"), x - 100, y, 100, 20, true);
        area("field", x - 100, y, 100, 20, () -> selected = true);
        tip("field", limit.help);
        if (selected) pen.quad(x - 96, y + 4, x - 96 + pen.width(value), y + 15,
                0x80607aab, 0x80607aab, 0x80607aab, 0x80607aab);
        boolean cursor = !selected && (System.nanoTime() / 350000000L & 1) == 0;
        pen.text(value + (cursor ? "_" : ""), x - 96, y + 6, 1, valid() ? 0xfff7f9ff : 0xffff7777);
        button("default", x + 6, y, 94, "Default " + limit.initial,
                () -> { selected = true; value = Integer.toString(limit.initial); });
        button("save", x - 100, y + 30, 97, "Done", valid() ? this::save : null);
        button("cancel", x + 3, y + 30, 97, "Cancel", this::dismiss);
    }

    private void save() {
        if (valid()) {
            Goals.manual();
            Config.edit(limit.key, Integer.toString(Integer.parseInt(value)));
            Config.flush();
            dismiss();
        }
    }
    @Override protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) save();
        else if (key == Keyboard.KEY_A && isCtrlKeyDown()) selected = true;
        else if (key == Keyboard.KEY_BACK || key == Keyboard.KEY_DELETE) {
            value = selected ? "" : value.substring(0, Math.max(0, value.length() - 1));
            selected = false;
        } else if (c >= '0' && c <= '9' || c == '-' && limit.min < 0 && (selected || value.isEmpty())) {
            if (selected) value = "";
            if (value.length() < 10) value += c;
            selected = false;
        } else super.keyTyped(c, key);
    }
}
