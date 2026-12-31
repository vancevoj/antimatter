package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.gui.font.AtlasGlyphProvider;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.function.BiConsumer;

/** Pictures in a text come from atlases that may not be there yet when the fonts of the title are put in. */
@Mixin(FontManager.class)
abstract class FontManagerLateMixin {
    @Shadow @Final private Map<Identifier, AtlasGlyphProvider> atlasProviders;

    @WrapOperation(method = "apply", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/model/sprite/AtlasManager;forEach(Ljava/util/function/BiConsumer;)V"))
    private void antimatter$there(AtlasManager atlases, BiConsumer<Identifier, TextureAtlas> put, Operation<Void> own) {
        own.call(atlases, (BiConsumer<Identifier, TextureAtlas>) (id, atlas) -> {
            if (atlas.missingSprite != null) put.accept(id, atlas);
        });
    }

    @Inject(method = "getSpriteFont", at = @At("HEAD"))
    private void antimatter$need(FontDescription.AtlasSprite contents, CallbackInfoReturnable<GlyphSource> cir) {
        if (!atlasProviders.containsKey(contents.atlasId())) FirstLoad.need();
    }
}
