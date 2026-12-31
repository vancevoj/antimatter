package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.terrain.DistantAnimals;
import ee.vance.antimatter.terrain.DistantSurface;
import ee.vance.antimatter.terrain.Terrain;
import ee.vance.antimatter.terrain.TurnReady;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The section draw loop. Everything around it stays vanilla (render state, translucency resort scheduling, the
 * vanilla shader setup, NeoForge's per-layer render stage event): only the loop's iterator is emptied and the layer
 * is drawn from the region store right after vanilla applied its shader.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererTerrainMixin {
    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
    @Shadow
    private net.minecraft.client.renderer.ViewArea viewArea;
    @Shadow
    private net.minecraft.client.multiplayer.ClientLevel level;
    @Shadow
    private SectionRenderDispatcher sectionRenderDispatcher;

    @Shadow @Final private net.minecraft.client.renderer.SectionOcclusionGraph sectionOcclusionGraph;
    @Unique private final TurnReady antimatter$ready = new TurnReady();

    /** Another camera's pass (a shader pack's shadow map): its sections are built too, after what the player sees. */
    @Inject(method = "compileSections", at = @At("RETURN"))
    private void antimatter$otherCameraBuilds(net.minecraft.client.Camera camera, CallbackInfo ci) {
        ee.vance.antimatter.terrain.ShadowDraw.wake(viewArea, sectionRenderDispatcher, level);
        antimatter$ready.prepare(camera, level, sectionOcclusionGraph, sectionRenderDispatcher);
    }

    /** Vanilla refilled the visible list (same size possible): draw lists keyed on it build again. */
    @Inject(method = "applyFrustum", at = @At("HEAD"))
    private void antimatter$terrainRefill(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        ee.vance.antimatter.frame.VisibleSections.refilled();
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void antimatter$frame(CallbackInfo ci) {
        if (antimatter$count != 0) antimatter$finishAnimals(true);
        Terrain.beginFrame();
    }

    @Inject(method = "renderSectionLayer", at = @At("HEAD"))
    private void antimatter$begin(RenderType renderType, PoseStack viewPose, double x, double y, double z, Matrix4f projection, CallbackInfo ci) {
        Terrain.beginLayer(renderType, x, y, z, viewPose.last().pose(), projection, visibleSections);
    }

    @WrapOperation(method = "renderSectionLayer", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;listIterator(I)Lit/unimi/dsi/fastutil/objects/ObjectListIterator;", remap = false))
    private ObjectListIterator<SectionRenderDispatcher.RenderSection> antimatter$iterator(
            ObjectArrayList<SectionRenderDispatcher.RenderSection> list, int index,
            Operation<ObjectListIterator<SectionRenderDispatcher.RenderSection>> original) {
        return Terrain.handling() ? Terrain.emptyIterator() : original.call(list, index);
    }

    @WrapOperation(method = "renderSectionLayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ShaderInstance;apply()V"))
    private void antimatter$draw(ShaderInstance shader, Operation<Void> apply) {
        if (Terrain.cutoutRestored(shader)) return;
        apply.call(shader);
        Terrain.drawLayer();
    }

    @Inject(method = "renderSectionLayer", at = @At("RETURN"))
    private void antimatter$end(RenderType renderType, PoseStack viewPose, double x, double y, double z, Matrix4f projection, CallbackInfo ci) {
        Terrain.endLayer();
    }

    // Defer only the entity calls that agree with the saved prefix. A changed
    // order or a shorter list replays every deferred call before the original flush.
    @Shadow private void renderEntity(Entity e, double x, double y, double z, float pt, PoseStack pose, MultiBufferSource out) {
        throw new AssertionError();
    }
    @Unique private final Entity[] antimatter$animals = new Entity[DistantAnimals.MAX];
    @Unique private final float[] antimatter$partial = new float[DistantAnimals.MAX];
    @Unique private int antimatter$count;
    @Unique private double antimatter$cx, antimatter$cy, antimatter$cz;
    @Unique private PoseStack antimatter$poses;
    @Unique private MultiBufferSource antimatter$buffer;

    @Inject(method = "renderEntity", at = @At("HEAD"), cancellable = true)
    private void antimatter$animal(Entity e, double x, double y, double z, float pt, PoseStack pose, MultiBufferSource out,
                                   CallbackInfo ci) {
        if (antimatter$count != 0 && (out != antimatter$buffer || pose != antimatter$poses
                || x != antimatter$cx || y != antimatter$cy || z != antimatter$cz)) DistantSurface.interrupt();
        if (DistantSurface.deferAnimal(e, x, y, z, pt)) {
            if (antimatter$count == 0) {
                antimatter$cx = x;
                antimatter$cy = y;
                antimatter$cz = z;
                antimatter$poses = pose;
                antimatter$buffer = out;
            }
            antimatter$animals[antimatter$count] = e;
            antimatter$partial[antimatter$count++] = pt;
            ci.cancel();
        } else if (antimatter$count > 0) {
            antimatter$finishAnimals(false);
        }
    }

    @Unique
    private void antimatter$finishAnimals(boolean matched) {
        int count = antimatter$count;
        antimatter$count = 0;
        for (int i = 0; i < count; i++) {
            Entity e = antimatter$animals[i];
            antimatter$animals[i] = null;
            if (!matched) renderEntity(e, antimatter$cx, antimatter$cy, antimatter$cz, antimatter$partial[i],
                    antimatter$poses, antimatter$buffer);
        }
        antimatter$poses = null;
        antimatter$buffer = null;
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endLastBatch()V"))
    private void antimatter$verifyAnimals(CallbackInfo ci) {
        boolean matched = DistantSurface.completeAnimals(antimatter$count);
        if (antimatter$count > 0) antimatter$finishAnimals(matched);
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endLastBatch()V"))
    private void antimatter$saveAnimals(CallbackInfo ci) {
        DistantSurface.afterAnimals();
    }
}
