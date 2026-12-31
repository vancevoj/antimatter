package ee.vance.antimatter.mixin.instant;

import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TitleScreen.class)
public interface TitleScreenAccess {
    @Accessor("splash")
    SplashRenderer antimatter$splash();

    @Accessor("splash")
    void antimatter$setSplash(SplashRenderer splash);

    @Accessor("logoRenderer")
    net.minecraft.client.gui.components.LogoRenderer antimatter$logo();
}
