package ee.vance.antimatter.plain;

import com.mojang.blaze3d.shaders.BlendMode;

/** For Antimatter's own shaders: whoever draws has set the blending already, as in later versions. */
public final class NeutralBlend extends BlendMode {
    @Override public void apply() { }
}
