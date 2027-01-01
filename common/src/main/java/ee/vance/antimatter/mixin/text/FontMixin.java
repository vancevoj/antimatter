package ee.vance.antimatter.mixin.text;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.gui.FontRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

import java.util.Arrays;

/** For every letter the game searches a text of 256 letters up to three times to find its place in the font picture. Once is enough. */
@Mixin(FontRenderer.class)
abstract class FontMixin {
    @Unique private static short[] am$places;

    @Unique private static int am$place(String all, int c) {
        if (all.length() != 256 || !Feature.TEXT.on() || c >= 65536) return all.indexOf(c);
        short[] p = am$places;
        if (p == null) {
            Arrays.fill(p = new short[65536], (short) -1);
            for (int i = 255; i >= 0; i--) p[all.charAt(i)] = (short) i;
            am$places = p;
        }
        return p[c];
    }

    @Redirect(method = "renderChar", at = @At(value = "INVOKE", target = "Ljava/lang/String;indexOf(I)I", remap = false)) private int am$draw(String all, int c) { return am$place(all, c); }
    @Redirect(method = "renderStringAtPos", at = @At(value = "INVOKE", target = "Ljava/lang/String;indexOf(I)I", remap = false)) private int am$write(String all, int c) { return am$place(all, c); }
    @Redirect(method = "getCharWidth", at = @At(value = "INVOKE", target = "Ljava/lang/String;indexOf(I)I", remap = false)) private int am$width(String all, int c) { return am$place(all, c); }
}
