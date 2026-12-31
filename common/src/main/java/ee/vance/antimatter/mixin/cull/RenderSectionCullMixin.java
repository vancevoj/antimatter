package ee.vance.antimatter.mixin.cull;

import ee.vance.antimatter.cull.CullSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block changes and published meshes in one sequence, so an occluder is only trusted once its mesh shows the change. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class RenderSectionCullMixin implements CullSection {
    /**
     * The sequence's value at the section's last change (render thread, as vanilla's own dirty flag): at least the number
     * of every task made before the change, below every task made after it, which is all the proof compares; no locked
     * instruction per change (a chunk's arrival dirties 648 sections).
     */
    @Unique
    private long antimatter$dirtySeq;
    @Unique
    private volatile long antimatter$publishedSeq;

    @Inject(method = "setDirty", at = @At("HEAD"))
    private void antimatter$changed(boolean playerChanged, CallbackInfo ci) {
        antimatter$dirtySeq = SEQ.get();
    }

    /** A rebuild task is made (its region is built here): it gets its number now. */
    @Inject(method = "createCompileTask", at = @At("RETURN"))
    private void antimatter$cullTaskMade(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Object> cir) {
        if (cir.getReturnValue() instanceof ee.vance.antimatter.cull.CullTask t) {
            t.antimatter$made(SEQ.incrementAndGet());
        }
    }

    /** A mesh is published (after the reference is set, so a reader never sees a new number with the old mesh): as recent as the task that made it (the empty singleton directly by the running task). */
    @Inject(method = "setCompiled", at = @At("RETURN"))
    private void antimatter$cullPublish(SectionRenderDispatcher.CompiledSection compiled, CallbackInfo ci) {
        long seq = compiled instanceof CullSection.Compiled c ? c.antimatter$cullTask() : 0;
        if (seq == 0 && compiled == SectionRenderDispatcher.CompiledSection.EMPTY) {
            seq = RUNNING.get()[0];
        }
        if (seq > 0) {
            antimatter$published(seq);
        }
    }

    @Override
    public long antimatter$dirtySeq() {
        return antimatter$dirtySeq;
    }

    @Override
    public long antimatter$publishedSeq() {
        return antimatter$publishedSeq;
    }

    @Override
    public void antimatter$published(long taskSeq) {
        if (taskSeq > antimatter$publishedSeq) {
            antimatter$publishedSeq = taskSeq;
        }
    }
}
