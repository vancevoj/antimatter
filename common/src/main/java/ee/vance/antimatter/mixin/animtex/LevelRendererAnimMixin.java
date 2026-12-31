package ee.vance.antimatter.mixin.animtex;

import ee.vance.antimatter.animtex.AnimTex;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Before the first terrain layer of a world pass: the visible sections' sprites are marked and owed uploads replayed. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererAnimMixin {
    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

    @Inject(method = {"setLevel", "allChanged"}, at = @At("HEAD"))
    private void antimatter$animWorldChange(CallbackInfo ci) {
        AnimTex.levelChanged();
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void antimatter$animPass(CallbackInfo ci) {
        AnimTex.newPass();
    }

    @Inject(method = "renderSectionLayer", at = @At("HEAD"))
    private void antimatter$animMark(CallbackInfo ci) {
        AnimTex.markVisible(visibleSections);
    }

    @Inject(method = "applyFrustum", at = @At("HEAD"))
    private void antimatter$animRefill(CallbackInfo ci) {
        ee.vance.antimatter.frame.VisibleSections.refilled();
    }
}
