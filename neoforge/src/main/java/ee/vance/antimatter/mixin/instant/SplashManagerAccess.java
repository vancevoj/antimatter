package ee.vance.antimatter.mixin.instant;

import net.minecraft.client.resources.SplashManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

@Mixin(SplashManager.class)
public interface SplashManagerAccess {
    @Accessor("splashes")
    List<String> antimatter$splashes();
}
