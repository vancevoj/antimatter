package rip.antimatter.mixin.fixes;

import com.mojang.blaze3d.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Minecraft keeps in mind what is bound to 12 textures at once and ends with an error at the thirteenth, although every graphics card takes at
 * least 32 for a picture and 80 in all. Mods that are made to run next to a shader mod use more, and count on that one to have made room (GGTU, #16).
 */
@Mixin(GlStateManager.class)
public abstract class TextureUnitsMixin {
    @ModifyConstant(method = "<clinit>", constant = @Constant(intValue = 12), require = 0)
    private static int antimatter$room(int units) {
        return 128;
    }
}
