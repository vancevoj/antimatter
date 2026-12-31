package ee.vance.antimatter.mixin.hud;

import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Glyph corners and UVs, so the FPS overlay can clip a rolling digit to its cell by cutting the quad (no scissor). */
@Mixin(BakedGlyph.class)
public interface BakedGlyphHudAccess {
    @Accessor("u0")
    float antimatter$u0();

    @Accessor("u1")
    float antimatter$u1();

    @Accessor("v0")
    float antimatter$v0();

    @Accessor("v1")
    float antimatter$v1();

    @Accessor("left")
    float antimatter$left();

    @Accessor("right")
    float antimatter$right();

    @Accessor("up")
    float antimatter$up();

    @Accessor("down")
    float antimatter$down();
}
