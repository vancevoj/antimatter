package ee.vance.antimatter.boot;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import ee.vance.antimatter.core.Log;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.ints.IntSets;
import net.minecraft.client.gui.font.providers.GlyphProviderDefinition;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The large font (a hundred thousand characters) while it is still being read: the title needs none of them as a rule. Whoever asks for a
 * character that no smaller font has waits here until the file is in, so nothing wrong is ever drawn.
 */
public final class LateFont implements GlyphProvider {
    private final CompletableFuture<GlyphProvider> real = new CompletableFuture<>();
    private final AtomicBoolean begun = new AtomicBoolean();
    private final GlyphProviderDefinition.Loader loader;
    private final ResourceManager manager;

    LateFont(GlyphProviderDefinition.Loader loader, ResourceManager manager) {
        this.loader = loader;
        this.manager = manager;
    }

    /** Reads the file, once. By a thread that has time, or by whoever needs a character before any thread got to it. */
    void read() {
        if (!begun.compareAndSet(false, true)) return;
        GlyphProvider p = null;
        try {
            p = loader.load(manager);
        } catch (Throwable e) {   // the game leaves such a font out as well
            Log.warn("Failed to load a font, leaving it out: " + e);
        } finally {
            real.complete(p);
        }
    }

    CompletableFuture<GlyphProvider> whenThere() {
        return real;
    }

    boolean there() {
        return real.isDone();
    }

    @Nullable GlyphProvider real() {
        read();
        return real.join();
    }

    @Override
    public @Nullable UnbakedGlyph getGlyph(int codepoint) {
        GlyphProvider p = real();
        return p == null ? null : p.getGlyph(codepoint);
    }

    @Override
    public IntSet getSupportedGlyphs() {
        GlyphProvider p = real();
        return p == null ? IntSets.EMPTY_SET : p.getSupportedGlyphs();
    }

    @Override
    public void close() {
        real.thenAccept(p -> {
            if (p != null) p.close();
        });
    }
}
