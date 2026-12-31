package ee.vance.antimatter.mixin.particle;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.particle.ParticleFast;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

/** Billboard particle quads written in one go (see {@link ParticleFast}); proven against vanilla on the first particle. */
@Mixin(SingleQuadParticle.class)
public abstract class SingleQuadParticleFastMixin extends Particle {
    protected SingleQuadParticleFastMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Shadow
    public abstract float getQuadSize(float scaleFactor);

    @Shadow
    protected abstract float getU0();

    @Shadow
    protected abstract float getU1();

    @Shadow
    protected abstract float getV0();

    @Shadow
    protected abstract float getV1();

    @Shadow
    public abstract void render(VertexConsumer buffer, net.minecraft.client.Camera camera, float partialTicks);

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void antimatter$fastQuad(VertexConsumer buffer, net.minecraft.client.Camera camera, float partialTicks, CallbackInfo ci) {
        if (!Feature.PARTICLE_FAST.on() || ParticleFast.proving) {
            return;
        }
        try {
            BufferBuilderParticleAccess a = ParticleFast.target(buffer);
            if (a == null) {
                return;
            }
            if (antimatter$state() <= 0 || ee.vance.antimatter.particle.ParticleFast.proofsLeft > 0) {
                if (antimatter$state() < 0) {
                    return;
                }
                // the first 256 particles drawn (any kind) are each drawn both ways and compared
                antimatter$prove(camera, partialTicks);
                if (antimatter$state() <= 0) {
                    return;
                }
            }
            // the same sums and getters in the game's order
            net.minecraft.world.phys.Vec3 eye = camera.getPosition();
            float x = (float) (net.minecraft.util.Mth.lerp((double) partialTicks, this.xo, this.x) - eye.x());
            float y = (float) (net.minecraft.util.Mth.lerp((double) partialTicks, this.yo, this.y) - eye.y());
            float z = (float) (net.minecraft.util.Mth.lerp((double) partialTicks, this.zo, this.z) - eye.z());
            Quaternionf q = antimatter$facing(camera, partialTicks);
            float size = this.getQuadSize(partialTicks);
            float u0 = this.getU0();
            float u1 = this.getU1();
            float v0 = this.getV0();
            float v1 = this.getV1();
            int light = this.getLightColor(partialTicks);
            ParticleFast.write(a, q, x, y, z, size, u0, u1, v0, v1, light, this.rCol, this.gCol, this.bCol, this.alpha);
            ci.cancel();
        } catch (Throwable t) {
            Guard.fail(Feature.PARTICLE_FAST, t);
        }
    }

    private static final Quaternionf antimatter$turned = new Quaternionf();

    private Quaternionf antimatter$facing(net.minecraft.client.Camera camera, float partialTicks) {
        return this.roll == 0.0F ? camera.rotation() : antimatter$turned.set(camera.rotation()).rotateZ(net.minecraft.util.Mth.lerp(partialTicks, this.oRoll, this.roll));
    }

    private static int antimatter$state() {
        return ee.vance.antimatter.particle.ParticleFastState.get();
    }

    /** This particle, both ways, into two scratch builders: every byte must match. */
    private void antimatter$prove(net.minecraft.client.Camera camera, float partialTicks) {
        net.minecraft.world.phys.Vec3 eye = camera.getPosition();
        float x = (float) (net.minecraft.util.Mth.lerp((double) partialTicks, this.xo, this.x) - eye.x());
        float y = (float) (net.minecraft.util.Mth.lerp((double) partialTicks, this.yo, this.y) - eye.y());
        float z = (float) (net.minecraft.util.Mth.lerp((double) partialTicks, this.zo, this.z) - eye.z());
        Quaternionf q = antimatter$facing(camera, partialTicks);
        byte[] ref;
        byte[] fast;
        try (ByteBufferBuilder b1 = new ByteBufferBuilder(256); ByteBufferBuilder b2 = new ByteBufferBuilder(256)) {
            BufferBuilder vanilla = new BufferBuilder(b1, VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            ParticleFast.proving = true;
            try {
                this.render(vanilla, camera, partialTicks);
            } finally {
                ParticleFast.proving = false;
            }
            BufferBuilder ours = new BufferBuilder(b2, VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            ParticleFast.write((BufferBuilderParticleAccess) ours, q, x, y, z, this.getQuadSize(partialTicks), this.getU0(), this.getU1(), this.getV0(),
                    this.getV1(), this.getLightColor(partialTicks), this.rCol, this.gCol, this.bCol, this.alpha);
            ref = bytes(vanilla.build());
            fast = bytes(ours.build());
        }
        String why = null;
        if (ref.length != fast.length || ref.length != 4 * 28) {
            why = "size " + ref.length + " vs " + fast.length;
        } else {
            for (int i = 0; i < ref.length; i++) {
                if (ref[i] != fast[i]) {
                    why = "byte " + i + ": " + ref[i] + " vs " + fast[i];
                    break;
                }
            }
        }
        ParticleFast.proven(why);
        ee.vance.antimatter.particle.ParticleFastState.set(why == null ? 1 : -1);
    }

    private static byte[] bytes(MeshData md) {
        if (md == null) {
            return new byte[0];
        }
        try (md) {
            ByteBuffer b = md.vertexBuffer();
            byte[] out = new byte[b.remaining()];
            b.get(out);
            return out;
        }
    }
}
