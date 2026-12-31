package ee.vance.antimatter.mixin.oledthings;

import ee.vance.antimatter.oled.OledSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every block change in a section gets a number from the shared sequence. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class RenderSectionSkyMixin implements OledSection {
    /** Written and read on the render thread (as vanilla's own dirty flag): see {@link ee.vance.antimatter.oled.OledDirt}. */
    @Unique
    private long antimatter$oledDirty;
    @Unique
    private volatile long antimatter$oledPublished;

    @Inject(method = "setDirty", at = @At("HEAD"))
    private void antimatter$oledChanged(boolean playerChanged, CallbackInfo ci) {
        antimatter$oledDirty = ee.vance.antimatter.oled.OledDirt.changed();
    }

    /**
     * A mesh is published (after the reference is set, so a reader never sees a new number with the old mesh): as recent as the task that made it (the empty singleton is published by the running task
     * directly, on its own thread).
     */
    @Inject(method = "setCompiled", at = @At("RETURN"))
    private void antimatter$oledPublish(SectionRenderDispatcher.CompiledSection compiled, CallbackInfo ci) {
        long seq = compiled instanceof OledSection.Compiled c ? c.antimatter$oledTask() : 0;
        if (seq == 0 && compiled == SectionRenderDispatcher.CompiledSection.EMPTY) {
            seq = RUNNING.get()[0];
        }
        COUNTS.incrementAndGet(2);
        if (seq > 0) {
            COUNTS.incrementAndGet(3);
            antimatter$oledPublished(seq);
            ee.vance.antimatter.oled.OledView.PUBLISHED.incrementAndGet();
        }
    }

    /** A rebuild task is made (its region is built here): it gets its number now. */
    @Inject(method = "createCompileTask", at = @At("RETURN"))
    private void antimatter$oledTaskMade(CallbackInfoReturnable<Object> cir) {
        if (cir.getReturnValue() instanceof OledSection.Task t) {
            t.antimatter$oledMade(SEQ.incrementAndGet());
        }
    }

    @Inject(method = "setOrigin", at = @At("HEAD"))
    private void antimatter$oledMoved(int x, int y, int z, CallbackInfo ci) {
        antimatter$oledDirty = SEQ.incrementAndGet();
    }

    @Override
    public long antimatter$oledDirtySeq() {
        return antimatter$oledDirty;
    }

    @Override
    public long antimatter$oledPublishedSeq() {
        return antimatter$oledPublished;
    }

    @Override
    public void antimatter$oledPublished(long taskSeq) {
        if (taskSeq > antimatter$oledPublished) {
            antimatter$oledPublished = taskSeq;
        }
    }
}
