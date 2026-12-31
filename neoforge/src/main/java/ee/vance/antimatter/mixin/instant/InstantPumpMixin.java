package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game is put together in one long constructor, nearly a second in which nobody looks at the window: the early screens
 * stood still and clicks and F11 waited. Between its steps they go on now. Not between the game renderer and the level
 * renderer: when the window's size changes the first one asks the second.
 */
@Mixin(Minecraft.class)
public abstract class InstantPumpMixin {
    @Inject(method = "<init>", require = 0, at = {
            @At(value = "NEW", target = "net/minecraft/server/packs/resources/ReloadableResourceManager"),
            @At(value = "NEW", target = "net/minecraft/client/resources/language/LanguageManager"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/texture/TextureManager"),
            @At(value = "NEW", target = "net/minecraft/client/resources/SkinManager"),
            @At(value = "NEW", target = "net/minecraft/client/sounds/SoundManager"),
            @At(value = "NEW", target = "net/minecraft/client/resources/SplashManager"),
            @At(value = "NEW", target = "net/minecraft/client/gui/font/FontManager"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/font/FontManager;createFont()Lnet/minecraft/client/gui/Font;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/color/block/BlockColors;createDefault()Lnet/minecraft/client/color/block/BlockColors;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/color/item/ItemColors;createDefault(Lnet/minecraft/client/color/block/BlockColors;)Lnet/minecraft/client/color/item/ItemColors;"),
            @At(value = "NEW", target = "net/minecraft/client/resources/model/ModelManager"),
            @At(value = "NEW", target = "net/minecraft/client/model/geom/EntityModelSet"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/BlockEntityWithoutLevelRenderer"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/entity/ItemRenderer"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/RenderBuffers"),
            @At(value = "NEW", target = "net/minecraft/client/gui/screens/social/PlayerSocialManager"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/block/BlockRenderDispatcher"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/entity/EntityRenderDispatcher"),
            @At(value = "NEW", target = "net/minecraft/client/particle/ParticleEngine"),
            @At(value = "NEW", target = "net/minecraft/client/resources/PaintingTextureManager"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/GameRenderer"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/GpuWarnlistManager"),
            @At(value = "NEW", target = "net/minecraft/client/gui/Gui"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/debug/DebugRenderer"),
            @At(value = "INVOKE", target = "Lcom/mojang/realmsclient/client/RealmsClient;create(Lnet/minecraft/client/Minecraft;)Lcom/mojang/realmsclient/client/RealmsClient;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;resizeDisplay()V"),
            @At(value = "NEW", target = "net/minecraft/client/telemetry/ClientTelemetryManager"),
            @At(value = "NEW", target = "net/minecraft/client/GameNarrator"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LoadingOverlay;registerTextures(Lnet/minecraft/client/Minecraft;)V"),
            @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/repository/PackRepository;openAllSelected()Ljava/util/List;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setOverlay(Lnet/minecraft/client/gui/screens/Overlay;)V")})
    private static void antimatter$pump(CallbackInfo ci) {
        InstantHome.pump();
    }
}
