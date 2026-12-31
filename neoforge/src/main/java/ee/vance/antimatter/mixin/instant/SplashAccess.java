package ee.vance.antimatter.mixin.instant;

import net.minecraft.client.gui.components.SplashRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SplashRenderer.class)
public interface SplashAccess {
    @Accessor("splash")
    String antimatter$text();
}
