package ee.vance.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The window is called Minecraft, from its first moment on: the loader's name in the task bar goes. */
@Mixin(Minecraft.class)
abstract class WindowNameMixin {
    @ModifyReturnValue(method = "createTitle", at = @At("RETURN"))
    private String antimatter$name(String title) {
        return title.replace("Minecraft NeoForge", "Minecraft");
    }
}
