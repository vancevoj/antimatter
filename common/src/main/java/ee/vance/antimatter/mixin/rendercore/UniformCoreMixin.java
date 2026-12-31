package ee.vance.antimatter.mixin.rendercore;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.shaders.Shader;
import com.mojang.blaze3d.shaders.Uniform;
import ee.vance.antimatter.mixin.gpu.ShaderInstanceGpuAccessor;
import ee.vance.antimatter.rendercore.CoreUniform;
import ee.vance.antimatter.rendercore.FastShader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * Vanilla 1.21.1 uploads every uniform on every apply (its dirty check is empty). A program keeps its values, so an
 * upload equal, bit for bit, to the one this uniform last made into the same program at the same location in the same
 * program epoch ({@link FastShader#programEpoch}: a frame at most, ended early by any program link) is skipped.
 * Only uniforms the render core vetted (a vanilla {@code ShaderInstance} whose uniforms all have locations) and only
 * while their own program is the bound one; anything else uploads as vanilla does and forgets the remembered value.
 *
 * <p>The skip is a condition on vanilla's three upload calls inside {@code upload} (vanilla has already cleared the
 * dirty flag there), so nothing is allocated per upload: a cancellable head hook built a callback object for every
 * uniform of every draw, 12 MB/s on the render thread of a weak computer.
 */
@Mixin(value = Uniform.class, remap = false)
public abstract class UniformCoreMixin implements CoreUniform {
    @Shadow private int location;
    @Shadow @Final private int count;
    @Shadow @Final private int type;
    @Shadow @Final private IntBuffer intValues;
    @Shadow @Final private FloatBuffer floatValues;
    @Shadow @Final private Shader parent;

    @Unique private boolean antimatter$skipOk;
    @Unique private int antimatter$lastLoc = Integer.MIN_VALUE;
    @Unique private int[] antimatter$last;
    /** {@link FastShader#programEpoch} of the remembered value: a later epoch uploads again (the program may be relinked). */
    @Unique private int antimatter$epoch = -1;

    @Override
    public void antimatter$allowSkip(boolean ok) {
        antimatter$skipOk = ok;
        antimatter$lastLoc = Integer.MIN_VALUE;
    }

    @Override
    public void antimatter$forget() {
        antimatter$lastLoc = Integer.MIN_VALUE;
    }

    @WrapWithCondition(method = "upload", at = {
            @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/shaders/Uniform;uploadAsInteger()V"),
            @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/shaders/Uniform;uploadAsFloat()V"),
            @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/shaders/Uniform;uploadAsMatrix()V")})
    private boolean antimatter$upload(Uniform self) {
        if (!antimatter$skipOk || !FastShader.upload() || parent == null
                || parent.getId() != ShaderInstanceGpuAccessor.antimatter$lastProgramId()) {
            antimatter$lastLoc = Integer.MIN_VALUE;
            return true;
        }
        int n = count;
        int[] last = antimatter$last;
        if (last == null || last.length != n) {
            last = antimatter$last = new int[n];
            antimatter$lastLoc = Integer.MIN_VALUE;
        }
        boolean same = antimatter$lastLoc == location && antimatter$epoch == FastShader.programEpoch;
        if (type <= 3) {
            for (int i = 0; i < n; i++) {
                int v = intValues.get(i);
                if (last[i] != v) {
                    last[i] = v;
                    same = false;
                }
            }
        } else {
            for (int i = 0; i < n; i++) {
                int v = Float.floatToRawIntBits(floatValues.get(i));
                if (last[i] != v) {
                    last[i] = v;
                    same = false;
                }
            }
        }
        if (same) {
            FastShader.countUpload(false);
            return false;
        }
        antimatter$lastLoc = location;
        antimatter$epoch = FastShader.programEpoch;
        FastShader.countUpload(true);
        return true;
    }
}
