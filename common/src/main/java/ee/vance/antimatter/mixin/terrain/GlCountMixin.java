package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import ee.vance.antimatter.modern.CountedDraws;
import org.lwjgl.opengl.ARBIndirectParameters;
import org.lwjgl.opengl.GL33C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Land that was looked at (Occlusion) has as many draws as the graphics card found: OpenGL. */
@Mixin(GlCommandEncoder.class)
abstract class GlCountMixin {
    @WrapOperation(method = "executeDrawIndirect", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBMultiDrawIndirect;glMultiDrawElementsIndirect(IIJII)V", remap = false))
    private void antimatter$many(int mode, int type, long offset, int count, int stride, Operation<Void> original, @Local(argsOnly = true) GlBuffer commands) {
        if (!antimatter$counted(commands, mode, type, offset, count)) original.call(mode, type, offset, count, stride);
    }

    /** Also a list of one: it may turn out empty. */
    @WrapOperation(method = "executeDrawIndirect", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBDrawIndirect;glDrawElementsIndirect(IIJ)V", remap = false))
    private void antimatter$one(int mode, int type, long offset, Operation<Void> original, @Local(argsOnly = true) GlBuffer commands) {
        if (!antimatter$counted(commands, mode, type, offset, 1)) original.call(mode, type, offset);
    }

    @Unique
    private static boolean antimatter$counted(GlBuffer commands, int mode, int type, long offset, int most) {
        long at = CountedDraws.at(commands.handle(), offset);
        if (at < 0) return false;
        GL33C.glBindBuffer(ARBIndirectParameters.GL_PARAMETER_BUFFER_ARB, (int) CountedDraws.numbers());
        ARBIndirectParameters.glMultiDrawElementsIndirectCountARB(mode, type, offset, at, most, 0);
        return true;
    }
}
