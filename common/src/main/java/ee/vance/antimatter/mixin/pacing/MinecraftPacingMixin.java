package ee.vance.antimatter.mixin.pacing;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.frame.Metronome;
import ee.vance.antimatter.frame.ScreenClock;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
public abstract class MinecraftPacingMixin {
    /** The swap and both input polls have already finished. Only the optional scheduler hint is conditional. */
    @WrapWithCondition(method = "runTick", require = 0,
            at = @At(value = "INVOKE", target = "Ljava/lang/Thread;yield()V", remap = false))
    private boolean antimatter$keepYield() {
        return !Metronome.uncappedPlay((Minecraft) (Object) this);
    }

    /** With VSync the wait for the screen is done here instead of in the swap. */
    @ModifyExpressionValue(method = "runTick", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getFramerateLimit()I"))
    private int antimatter$screenClock(int fps) {
        return ScreenClock.limit((Minecraft) (Object) this, fps);
    }

    /** Vanilla's frame limiter, replaced by the fixed-grid one when the feature is on. */
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;limitDisplayFPS(I)V"))
    private void antimatter$limit(int fps, Operation<Void> original) {
        if (Feature.METRONOME.on()) {
            Metronome.limit(fps);
            if (Feature.METRONOME.on()) {
                return;
            }
        }
        original.call(fps);
    }
}
