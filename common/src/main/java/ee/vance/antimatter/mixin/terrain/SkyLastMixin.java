package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPass;
import ee.vance.antimatter.modern.SkyLast;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The sky is painted after the land, where nothing stands (SkyLast). */
@Mixin(LevelRenderer.class)
abstract class SkyLastMixin {
    @Unique private Runnable antimatter$sky;

    @WrapOperation(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SkyRenderer;render(Lnet/minecraft/client/renderer/state/level/SkyRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;Lorg/joml/Vector4f;)V"))
    private void antimatter$wait(SkyRenderer sky, SkyRenderState state, RenderPass pass, Vector4f fog, Operation<Void> original) {
        if (SkyLast.on()) antimatter$sky = () -> original.call(sky, state, pass, fog);
        else original.call(sky, state, pass, fog);
    }

    @WrapOperation(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;executeSolid(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/commands/RenderPass;Z)V"))
    private void antimatter$after(LevelRenderer self, ChunkSectionsToRender land, ChunkSectionsToRender.ImprovedFogTextures fog, FeatureRenderDispatcher.PreparedFrame features,
                                  RenderPass pass, boolean waterMask, Operation<Void> original) {
        Runnable sky = antimatter$sky;
        antimatter$sky = null;
        original.call(self, land, fog, features, pass, waterMask);
        if (sky != null) sky.run();
    }
}
