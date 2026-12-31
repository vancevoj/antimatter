package ee.vance.antimatter.mixin.cull;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.cull.CullSection;
import ee.vance.antimatter.cull.CullTask;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.CompletableFuture;

/**
 * A rebuild task remembers when it was made (numbered by {@code createCompileTask}; an injection into the task's own
 * constructor never landed); the compiled section it makes while it runs carries that number, and
 * publishing it marks the section's mesh as that recent. (The earlier wrap of the {@code setCompiled} call inside the
 * task, a wildcard method selector over a call that sits in a lambda, left every mesh's number at 0, so no mesh ever
 * counted as current and the terrain layer proof never held.)
 */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
public abstract class RebuildTaskCullMixin implements CullTask {
    @Unique
    private long antimatter$seq;

    @Override
    public long antimatter$seq() {
        return antimatter$seq;
    }

    @Override
    public void antimatter$made(long seq) {
        if (antimatter$seq == 0) {
            antimatter$seq = seq;
        }
    }

    @WrapMethod(method = "doTask")
    private CompletableFuture<?> antimatter$running(SectionBufferBuilderPack pack, Operation<CompletableFuture<?>> original) {
        long[] cur = CullSection.RUNNING.get();
        long prev = cur[0];
        cur[0] = antimatter$seq;
        try {
            return original.call(pack);
        } finally {
            cur[0] = prev;
        }
    }
}
