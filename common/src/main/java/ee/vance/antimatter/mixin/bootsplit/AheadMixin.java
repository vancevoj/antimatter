package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.language.LanguageManager;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** What the title needs is read while the game is still being put together, not only after that. */
@Mixin(Minecraft.class)
abstract class AheadMixin {
    @Shadow @Final private LanguageManager languageManager;
    @Shadow @Final private TextureManager textureManager;
    @Shadow @Final private ShaderManager shaderManager;
    @Shadow @Final private AtlasManager atlasManager;
    @Shadow @Final private FontManager fontManager;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;updateFontOptions()V"))
    private void antimatter$ahead(Minecraft self, Operation<Void> own) {
        own.call(self);
        FirstLoad.ahead(self, languageManager, textureManager, shaderManager, atlasManager, fontManager);
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/repository/PackRepository;openAllSelected()Ljava/util/List;"))
    private List<PackResources> antimatter$opened(PackRepository packs, Operation<List<PackResources>> own) {
        return FirstLoad.packs(packs, () -> own.call(packs));
    }
}
