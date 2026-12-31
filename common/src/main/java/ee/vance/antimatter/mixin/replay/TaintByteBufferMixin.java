package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import ee.vance.antimatter.replay.RecorderMark;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sentinel: any vertex written into a buffer that is not the recorder's, whatever buffer source or batching mod
 * handed it out (ImmediatelyFast replaces vanilla's buffer sources, so a hook on BufferSource alone misses them).
 * Every BufferBuilder write, vanilla or bulk, reserves its bytes here.
 */
@Mixin(ByteBufferBuilder.class)
public abstract class TaintByteBufferMixin implements RecorderMark {
    @Unique
    private boolean antimatter$recorder;

    @Override
    public boolean antimatter$isRecorder() {
        return antimatter$recorder;
    }

    @Override
    public void antimatter$setRecorder(boolean recorder) {
        antimatter$recorder = recorder;
    }

    @ModifyReturnValue(require = 0, method = "reserve", at = @At("RETURN"))
    private long antimatter$reserve(long pointer) {
        if (Taint.on && !antimatter$recorder) {
            Taint.mark(Taint.FOREIGN_BUFFER);
        }
        return pointer;
    }
}
