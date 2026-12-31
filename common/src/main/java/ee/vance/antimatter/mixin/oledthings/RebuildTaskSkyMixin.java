package ee.vance.antimatter.mixin.oledthings;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.oled.OledSection;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.CompletableFuture;

/**
 * A rebuild task remembers when it was made (numbered by {@code createCompileTask}, which builds its region; an
 * injection into the task's own constructor never landed). While it runs, the compiled section it
 * makes is stamped with that number, so publishing it ({@code setCompiled}, possibly later and on another thread)
 * marks the section's mesh as that recent.
 */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
public abstract class RebuildTaskSkyMixin implements OledSection.Task {
    @Unique
    private long antimatter$oledSeq;

    @Override
    public long antimatter$oledSeq() {
        return antimatter$oledSeq;
    }

    @Override
    public void antimatter$oledMade(long seq) {
        if (antimatter$oledSeq == 0) {
            antimatter$oledSeq = seq;
        }
    }

    @WrapMethod(method = "doTask")
    private CompletableFuture<?> antimatter$oledRunning(SectionBufferBuilderPack pack, Operation<CompletableFuture<?>> original) {
        OledSection.COUNTS.incrementAndGet(0);
        long[] cur = OledSection.RUNNING.get();
        long prev = cur[0];
        cur[0] = antimatter$oledSeq;
        try {
            return original.call(pack);
        } finally {
            cur[0] = prev;
        }
    }
}
