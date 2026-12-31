package ee.vance.antimatter.mixin.seclists;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.frame.SectionLists;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The dirty scan and the block entity loop walk the short lists of {@link SectionLists}. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererListsMixin {
    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

    @WrapOperation(method = "compileSections", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;iterator()Lit/unimi/dsi/fastutil/objects/ObjectListIterator;"))
    private ObjectListIterator<SectionRenderDispatcher.RenderSection> antimatter$dirtyWalk(ObjectArrayList<SectionRenderDispatcher.RenderSection> list,
                                                                                          Operation<ObjectListIterator<SectionRenderDispatcher.RenderSection>> original) {
        return list == visibleSections ? SectionLists.dirty(list, original) : original.call(list);
    }

    // The original iterator is always constructed. Only replace its result after the final empty path is proven.
    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;iterator()Lit/unimi/dsi/fastutil/objects/ObjectListIterator;"))
    private ObjectListIterator<SectionRenderDispatcher.RenderSection> antimatter$beWalk(ObjectListIterator<SectionRenderDispatcher.RenderSection> original) {
        return SectionLists.blockEntities(visibleSections, original);
    }

    @Inject(method = "applyFrustum", at = @At("HEAD"))
    private void antimatter$listsRefill(CallbackInfo ci) {
        ee.vance.antimatter.frame.VisibleSections.refilled();
    }

    @Inject(method = {"allChanged", "setLevel"}, at = @At("HEAD"))
    private void antimatter$listsCleared(CallbackInfo ci) {
        SectionLists.changed();
    }
}
