package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.StartDisplay;
import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Main.class)
abstract class ForgeWait {
    @ModifyArg(method = "main", index = 1, remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/fml/loading/BackgroundWaiter;runAndTick(Ljava/lang/Runnable;Ljava/lang/Runnable;)V"))
    private static Runnable antimatter$bootstrap(Runnable draw) {
        return StartDisplay.progress(draw);
    }
}
