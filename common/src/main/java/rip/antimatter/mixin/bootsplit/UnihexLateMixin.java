package rip.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.datafixers.util.Either;
import rip.antimatter.boot.SplitLoad;
import net.minecraft.client.gui.font.providers.GlyphProviderDefinition;
import net.minecraft.client.gui.font.providers.UnihexProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The title does not wait for the large font (see {@link rip.antimatter.boot.LateFont}). */
@Mixin(UnihexProvider.Definition.class)
abstract class UnihexLateMixin {
    @ModifyReturnValue(method = "unpack", at = @At("RETURN"))
    private Either<GlyphProviderDefinition.Loader, GlyphProviderDefinition.Reference> antimatter$late(Either<GlyphProviderDefinition.Loader, GlyphProviderDefinition.Reference> own) {
        return SplitLoad.lateFont(own);
    }
}
