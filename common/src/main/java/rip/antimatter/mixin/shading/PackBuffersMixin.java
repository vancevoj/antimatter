package rip.antimatter.mixin.shading;

import rip.antimatter.shading.PackVertices;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.settings.GameSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(OpenGlHelper.class)
abstract class PackBuffersMixin {
    // Keep the driver's support check and the player's saved preference intact.
    @Redirect(method = "useVbo", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/settings/GameSettings;useVbo:Z"))
    private static boolean am$materials(GameSettings settings) {
        return settings.useVbo || PackVertices.required();
    }
}
