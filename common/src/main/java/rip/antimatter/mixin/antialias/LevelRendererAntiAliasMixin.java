package rip.antimatter.mixin.antialias;

import rip.antimatter.scale.AntiAlias;
import net.minecraft.client.Camera;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** render.antiAlias: rain and snow are no part of the mean of several frames, they would fade away in it. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererAntiAliasMixin {
    @Shadow private ClientLevel level;

    @Inject(method = "renderLevel", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=weather"))
    private void antimatter$dry(PoseStack turn, float partial, long end, boolean outline, Camera camera, GameRenderer renderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
        AntiAlias.beforeWeather(level == null ? 0 : level.getRainLevel(1));
    }
}
