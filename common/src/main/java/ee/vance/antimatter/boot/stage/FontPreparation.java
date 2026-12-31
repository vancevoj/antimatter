package ee.vance.antimatter.boot.stage;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.SpaceProvider;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.client.gui.font.AllMissingGlyphProvider;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.font.providers.BitmapProvider;
import net.minecraft.client.gui.font.providers.UnihexProvider;

import java.util.List;
import java.util.Set;

public final class FontPreparation {
    private FontPreparation() {}

    private static final class Rules {
        static final boolean STOCK = unchanged();

        private static boolean unchanged() {
            if (ForeignMixins.touching(FontManager.class.getName(), Set.of("finalizeProviderLoading")) != null) return false;
            for (Class<?> type : List.of(UnihexProvider.class, BitmapProvider.class, SpaceProvider.class, AllMissingGlyphProvider.class)) {
                if (ForeignMixins.touching(type.getName(), Set.of("getGlyph", "getSupportedGlyphs")) != null) return false;
            }
            return true;
        }
    }

    /** These exact classes already hold their glyphs in memory. A lookup has no side effects. */
    static boolean readOnly(Class<?> type) {
        return type == UnihexProvider.class || type == BitmapProvider.class
                || type == SpaceProvider.class || type == AllMissingGlyphProvider.class;
    }

    public static boolean alreadyLoaded(List<GlyphProvider.Conditional> chain) {
        for (GlyphProvider.Conditional item : chain) {
            if (!readOnly(item.provider().getClass())) return false;
        }
        return Rules.STOCK;
    }
}
