package ee.vance.antimatter.mixin.uploads;

import ee.vance.antimatter.chunks.UploadTag;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask")
abstract class CompileTaskMixin implements UploadTag {
    @Shadow
    @Final
    protected boolean isHighPriority;

    @Unique
    private volatile boolean antimatter$player;

    @Override
    public boolean antimatter$player() {
        return antimatter$player;
    }

    @Override
    public void antimatter$markPlayer() {
        antimatter$player = true;
    }

    @Override
    public boolean antimatter$highPriority() {
        return isHighPriority;
    }
}
