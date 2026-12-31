package ee.vance.antimatter.mixin.oled;

import ee.vance.antimatter.terrain.Oled;
import ee.vance.antimatter.terrain.OledSection;
import ee.vance.antimatter.terrain.OledTask;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** OLED world bookkeeping on each render section: when it was last in the (predicted) view, eviction state. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionOledMixin implements OledSection {
    @Shadow
    protected abstract boolean cancelTasks();

    @Unique
    private long antimatter$seen;
    @Unique
    private int antimatter$visible = Integer.MIN_VALUE;
    @Unique
    private int antimatter$graph;
    @Unique
    private volatile boolean antimatter$evicted;
    @Unique
    private volatile int antimatter$gen;
    @Unique
    private volatile long antimatter$madeNs;

    @Override
    public long antimatter$oledSeen() {
        return antimatter$seen;
    }

    @Override
    public void antimatter$oledSeen(long ms) {
        antimatter$seen = ms;
    }

    @Override
    public int antimatter$oledVisible() {
        return antimatter$visible;
    }

    @Override
    public void antimatter$oledVisible(int frame) {
        antimatter$visible = frame;
    }

    @Override
    public int antimatter$oledGraph() {
        return antimatter$graph;
    }

    @Override
    public void antimatter$oledGraph(int pass) {
        antimatter$graph = pass;
    }

    @Override
    public boolean antimatter$oledEvicted() {
        return antimatter$evicted;
    }

    @Override
    public void antimatter$oledEvicted(boolean evicted) {
        if (evicted) {
            antimatter$gen++;
        }
        antimatter$evicted = evicted;
    }

    @Override
    public int antimatter$oledGen() {
        return antimatter$gen;
    }

    @Override
    public void antimatter$oledCancel() {
        cancelTasks();
    }

    @Inject(method = "createCompileTask", at = @At("RETURN"))
    private void antimatter$oledTask(CallbackInfoReturnable<Object> cir) {
        antimatter$madeNs = System.nanoTime();
        Oled.taskMade((SectionRenderDispatcher.RenderSection) (Object) this);
        if (cir.getReturnValue() instanceof OledTask t) {
            t.antimatter$oledGen(antimatter$gen);
        }
    }

    @Inject(method = "setCompiled", at = @At("RETURN"))
    private void antimatter$oledPublished(CallbackInfo ci) {
        long made = antimatter$madeNs;
        antimatter$madeNs = 0;
        Oled.published((SectionRenderDispatcher.RenderSection) (Object) this, made);
    }

    @Inject(method = "reset", at = @At("RETURN"))
    private void antimatter$oledReset(CallbackInfo ci) {
        antimatter$evicted = false;
    }
}
