package ee.vance.antimatter.mixin.buildorder;

import ee.vance.antimatter.chunks.BuildOrder;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicBoolean;

/** The section a compile task builds comes from the task constructor's outer instance argument. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask")
abstract class CompileTaskOrderMixin implements BuildOrder.Task {
    @Shadow
    @Final
    protected AtomicBoolean isCancelled;

    @Shadow
    @Final
    protected double distAtCreation;

    @Unique
    private SectionRenderDispatcher.RenderSection antimatter$section;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$init(SectionRenderDispatcher.RenderSection section, double dist, boolean highPriority, CallbackInfo ci) {
        antimatter$section = section;
    }

    @Override
    public boolean antimatter$cancelled() {
        return isCancelled.get();
    }

    @Override
    public double antimatter$dist0() {
        return distAtCreation;
    }

    @Override
    public AABB antimatter$box() {
        SectionRenderDispatcher.RenderSection s = antimatter$section;
        return s == null ? null : s.getBoundingBox();
    }
}
