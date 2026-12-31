package ee.vance.antimatter.mixin.fixes;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game's clock is GLFW's timer until Minecraft.destroy switches it back to System.nanoTime at its very end, after
 * GLFW is gone. An integrated server still stopping in between (a quit while a world loads) reads that clock and dies
 * with a NullPointerException inside GLFW. The switch happens at the start of the quit instead, and the new clock goes on
 * from the time of the old one: it counts from the start of the computer, and a server that saw the jump said in the log
 * that it is days behind.
 */
@Mixin(Minecraft.class)
abstract class QuitTimeSourceMixin {
    @Inject(method = "destroy", at = @At("HEAD"))
    private void antimatter$plainClockOnQuit(CallbackInfo ci) {
        long ahead = Util.getNanos() - System.nanoTime();
        Util.timeSource = () -> System.nanoTime() + ahead;
    }
}
