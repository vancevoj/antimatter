package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.modern.Fog;
import ee.vance.antimatter.modern.GpuPasses;
import ee.vance.antimatter.modern.ListsEnd;
import ee.vance.antimatter.modern.SectionDraws;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.Util;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Objects;

/** The lists of sections to draw come from SectionDraws. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererDrawsMixin {
    @Shadow @Final private TextureManager textureManager;
    @Shadow @Final private LevelRenderState levelRenderState;
    @Shadow @Final private OptionsRenderState optionsRenderState;

    @Shadow
    private boolean shouldRenderSky() {
        throw new AssertionError();
    }

    @Inject(method = "submitBlockDestroyAnimation", at = @At("HEAD"))
    private void antimatter$cracks(PoseStack pose, SubmitNodeCollector nodes, LevelRenderState level, CallbackInfo ci) {
        Fog.cracks(!level.blockBreakingRenderStates.isEmpty());
    }

    @Inject(method = "prepareChunkRendersIndirect", at = @At("HEAD"), cancellable = true)
    private void antimatter$lists(Matrix4fc view, boolean ordered, CallbackInfoReturnable<ChunkSectionsToRender> ci) {
        antimatter$make(view, ordered, true, ci);
    }

    /** The same where the game may not use indirect draws (OpenGL on Intel's built-in graphics, old cards). */
    @Inject(method = "prepareChunkRenders", at = @At("HEAD"), cancellable = true)
    private void antimatter$plainLists(Matrix4fc view, boolean ordered, CallbackInfoReturnable<ChunkSectionsToRender> ci) {
        antimatter$make(view, ordered, false, ci);
    }

    @Unique
    private void antimatter$make(Matrix4fc view, boolean ordered, boolean indirect, CallbackInfoReturnable<ChunkSectionsToRender> ci) {
        ListsEnd.made = null;
        if (!Feature.TERRAIN.on()) return;
        try {
            var atlas = textureManager.getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
            Fog.take(levelRenderState, optionsRenderState, Minecraft.getInstance().level, shouldRenderSky());
            var picture = Minecraft.getInstance().gameRenderer.mainRenderTarget();
            // What decides where land has holes, apart from the view, and how large the picture is.
            int holes = Objects.hash(optionsRenderState.textureFiltering, optionsRenderState.maxAnisotropyValue, levelRenderState.renderWireframeTerrain, System.identityHashCode(atlas), picture.width, picture.height);
            ChunkSectionsToRender made = SectionDraws.prepare((LevelRenderer) (Object) this, view, levelRenderState.cameraRenderState.pos, ordered,
                    Util.toMillis(optionsRenderState.chunkSectionFadeInTime), atlas.getWidth(0), atlas.getHeight(0), holes, indirect);
            if (made == null) return;
            if (ListsEnd.needed) ListsEnd.made = made; // the rest of the method runs through without a section
            else ci.setReturnValue(made);
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN, t);
        }
    }

    /** Nothing left to collect when our lists are there already (ListsEnd). */
    @WrapOperation(method = {"prepareChunkRenders", "prepareChunkRendersIndirect"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;extractSectionDrawGroups(ZLjava/util/List;Ljava/util/Map;)I"))
    private int antimatter$collected(LevelRenderer self, boolean ordered, java.util.List<?> infos, java.util.Map<?, ?> groups, Operation<Integer> game) {
        return ListsEnd.made != null ? 0 : game.call(self, ordered, infos, groups);
    }

    /** Land in two steps: what was seen before, then what that leaves open (Occlusion). */
    @WrapOperation(method = "executeSolid", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;ZZ)V"))
    private void antimatter$steps(ChunkSectionsToRender draws, ChunkSectionLayerGroup group, RenderPass pass, GpuSampler sampler, GpuTextureView atlas,
                                  ChunkSectionsToRender.ImprovedFogTextures fog, boolean wireframe, boolean waterMask, Operation<Void> original) {
        SectionDraws.landStarts(pass);
        original.call(draws, group, pass, sampler, atlas, fog, wireframe, waterMask);
        long t = System.nanoTime();
        ChunkSectionsToRender rest = SectionDraws.rest(draws);
        if (rest != null) {
            GpuPasses.step = ", second step";
            original.call(rest, group, pass, sampler, atlas, fog, wireframe, waterMask);
            GpuPasses.step = "";
        }
        SectionDraws.landEnds(pass, rest == null ? 0 : System.nanoTime() - t);
    }

    @Inject(method = "clearVisibleSections", at = @At("RETURN"))
    private void antimatter$picked(CallbackInfo ci) {
        SectionDraws.picked();
    }
}
