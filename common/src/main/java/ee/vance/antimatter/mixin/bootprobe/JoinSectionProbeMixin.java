package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinProbe;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Join probe (vanilla renderer): when the player's own section gets its mesh task and when its mesh is in. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class JoinSectionProbeMixin {
    @Inject(method = "createCompileTask", at = @At("RETURN"), require = 0)
    private void antimatter$task(CallbackInfoReturnable<Object> cir) {
        JoinProbe.sectionEvent(((SectionRenderDispatcher.RenderSection) (Object) this).getOrigin(), "client.playerSection.task");
    }

    @Inject(method = "setCompiled", at = @At("HEAD"), require = 0)
    private void antimatter$compiled(CallbackInfo ci) {
        JoinProbe.sectionEvent(((SectionRenderDispatcher.RenderSection) (Object) this).getOrigin(), "client.playerSection.meshed");
    }
}
