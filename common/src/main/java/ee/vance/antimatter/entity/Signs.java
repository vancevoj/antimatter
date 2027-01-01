package ee.vance.antimatter.entity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.text.ITextComponent;

import java.util.*;

/** The lines of a sign, broken and written out once instead of in every frame. */
public final class Signs {
    // Render thread only. A world can unload without keeping its signs alive here.
    private static final Map<TileEntitySign, Signs> LINES = new WeakHashMap<TileEntitySign, Signs>();

    private static Signs lines(TileEntitySign sign) {
        Signs lines = LINES.get(sign);
        if (lines == null) LINES.put(sign, lines = new Signs());
        return lines;
    }

    private final ITextComponent[] of = new ITextComponent[4];
    @SuppressWarnings("unchecked") private final List<ITextComponent>[] split = new List[4];
    private final String[] text = new String[4];
    private long until;

    /** GuiUtilRenderComponents.splitText for a line of this sign. */
    public static List<ITextComponent> split(TileEntitySign s, ITextComponent c, int width, FontRenderer f, boolean a, boolean b) {
        Signs me = lines(s);
        long now = Minecraft.getSystemTime();
        if (now > me.until || now < me.until - 2000) { // another language or font: soon enough
            me.until = now + 2000;
            java.util.Arrays.fill(me.of, null);
        }
        for (int i = 0; i < 4 && i < s.signText.length; i++) if (s.signText[i] == c) {
            if (me.of[i] != c) {
                me.split[i] = GuiUtilRenderComponents.splitText(c, width, f, a, b);
                me.text[i] = null;
                me.of[i] = c;
            }
            return me.split[i];
        }
        return GuiUtilRenderComponents.splitText(c, width, f, a, b);
    }

    public static String text(TileEntitySign s, ITextComponent c) {
        Signs me = lines(s);
        for (int i = 0; i < 4; i++) if (me.of[i] != null && me.split[i] != null && !me.split[i].isEmpty() && me.split[i].get(0) == c) return me.text[i] != null ? me.text[i] : (me.text[i] = c.getFormattedText());
        return c.getFormattedText();
    }
}
