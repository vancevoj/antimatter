package ee.vance.antimatter.boot.stage;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.SpaceProvider;
import net.minecraft.client.gui.font.AllMissingGlyphProvider;
import net.minecraft.client.gui.font.providers.BitmapProvider;
import net.minecraft.client.gui.font.providers.UnihexProvider;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FontPreparationTest {
    @Test
    void onlyExactReadOnlyProvidersCanSkipTheScan() {
        assertTrue(FontPreparation.readOnly(UnihexProvider.class));
        assertTrue(FontPreparation.readOnly(BitmapProvider.class));
        assertTrue(FontPreparation.readOnly(SpaceProvider.class));
        assertTrue(FontPreparation.readOnly(AllMissingGlyphProvider.class));
        assertFalse(FontPreparation.readOnly(GlyphProvider.class));
        assertFalse(FontPreparation.readOnly(new AllMissingGlyphProvider() {}.getClass()));
    }

    @Test
    void anyLazyProviderPreservesTheWholeChainWithoutInvokingIt() {
        GlyphProvider external = () -> { throw new AssertionError("custom provider was queried"); };
        var chain = List.of(new GlyphProvider.Conditional(new AllMissingGlyphProvider(), null),
                new GlyphProvider.Conditional(external, null));
        assertFalse(FontPreparation.alreadyLoaded(chain));
        assertSame(external, chain.getLast().provider());
    }
}
