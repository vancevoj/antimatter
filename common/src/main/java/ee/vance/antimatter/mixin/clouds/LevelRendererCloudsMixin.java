package ee.vance.antimatter.mixin.clouds;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.Clouds;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The cloud pass (see {@link Clouds}): vanilla's {@code renderClouds} with vanilla's own state machine fields, our mesh
 * and passes. When vanilla's code runs instead, its buffer is first brought up to the last build if ours made that one.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererCloudsMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Nullable private ClientLevel level;
    @Shadow private int ticks;
    @Shadow private boolean generateClouds;
    @Shadow @Nullable private VertexBuffer cloudBuffer;
    @Shadow private int prevCloudX;
    @Shadow private int prevCloudY;
    @Shadow private int prevCloudZ;
    @Shadow private Vec3 prevCloudColor;
    @Shadow @Nullable private CloudStatus prevCloudsType;

    @Shadow
    protected abstract MeshData buildClouds(Tesselator tesselator, double x, double y, double z, Vec3 cloudColor);

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void antimatter$clouds(PoseStack poseStack, Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick,
                                   double camX, double camY, double camZ, CallbackInfo ci) {
        if (this.level == null) {
            return;
        }
        if (Clouds.use(this.minecraft)) {
            try {
                antimatter$render(poseStack, frustumMatrix, projectionMatrix, partialTick, camX, camY, camZ);
                ci.cancel();
                return;
            } catch (Throwable t) {
                Guard.fail(Feature.CLOUDS, t);
            }
        }
        if (Clouds.vanillaStale()) {
            // our path made the last build: vanilla's buffer gets that build before vanilla's code looks at it
            Clouds.vanillaRebuild(true);
            try {
                if (this.cloudBuffer != null) {
                    this.cloudBuffer.close();
                }
                this.cloudBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                this.cloudBuffer.bind();
                this.cloudBuffer.upload(this.buildClouds(Tesselator.getInstance(), Clouds.rx(), Clouds.ry(), Clouds.rz(), Clouds.rcol()));
                VertexBuffer.unbind();
            } finally {
                Clouds.vanillaRebuild(false);
            }
        }
    }

    @Inject(method = "buildClouds", at = @At("HEAD"))
    private void antimatter$vanillaBuild(Tesselator tesselator, double x, double y, double z, Vec3 cloudColor,
                                         CallbackInfoReturnable<MeshData> cir) {
        Clouds.built(x, y, z, cloudColor, this.prevCloudsType == CloudStatus.FANCY, false);
    }

    /** Vanilla's renderClouds line for line, with our mesh and draw. */
    @Unique
    private void antimatter$render(PoseStack poseStack, Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick,
                                   double camX, double camY, double camZ) {
        ClientLevel lvl = this.level;
        if (lvl.effects().renderClouds(lvl, this.ticks, partialTick, poseStack, camX, camY, camZ, frustumMatrix, projectionMatrix)) {
            return;
        }
        float f = lvl.effects().getCloudHeight();
        if (Float.isNaN(f)) {
            return;
        }
        double d1 = (double) (((float) this.ticks + partialTick) * 0.03F);
        double d2 = (camX + d1) / 12.0;
        double d3 = (double) (f - (float) camY + 0.33F);
        double d4 = camZ / 12.0 + 0.33F;
        d2 -= (double) (Mth.floor(d2 / 2048.0) * 2048);
        d4 -= (double) (Mth.floor(d4 / 2048.0) * 2048);
        float f3 = (float) (d2 - (double) Mth.floor(d2));
        float f4 = (float) (d3 / 4.0 - (double) Mth.floor(d3 / 4.0)) * 4.0F;
        float f5 = (float) (d4 - (double) Mth.floor(d4));
        Vec3 vec3 = lvl.getCloudColor(partialTick);
        int i = (int) Math.floor(d2);
        int j = (int) Math.floor(d3 / 4.0);
        int k = (int) Math.floor(d4);
        if (i != this.prevCloudX
                || j != this.prevCloudY
                || k != this.prevCloudZ
                || this.minecraft.options.getCloudsType() != this.prevCloudsType
                || this.prevCloudColor.distanceToSqr(vec3) > 2.0E-4) {
            this.prevCloudX = i;
            this.prevCloudY = j;
            this.prevCloudZ = k;
            this.prevCloudColor = vec3;
            this.prevCloudsType = this.minecraft.options.getCloudsType();
            this.generateClouds = true;
        }

        if (this.generateClouds) {
            this.generateClouds = false;
            Clouds.built(d2, d3, d4, vec3, this.prevCloudsType == CloudStatus.FANCY, true);
            if (this.cloudBuffer != null) {
                this.cloudBuffer.close(); // no longer the last build; rebuilt from the record if vanilla's code runs again
                this.cloudBuffer = null;
            }
        }
        boolean any = Clouds.ensure(d3);

        FogRenderer.levelFogColor();
        poseStack.pushPose();
        try {
            poseStack.mulPose(frustumMatrix);
            poseStack.scale(12.0F, 1.0F, 12.0F);
            poseStack.translate(-f3, f4, -f5);
            if (any) {
                Clouds.draw(poseStack.last().pose(), projectionMatrix, this.prevCloudsType == CloudStatus.FANCY);
            }
        } finally {
            poseStack.popPose();
        }
    }
}
