package ee.vance.antimatter.mixin.textlayout;

import ee.vance.antimatter.fx.TextLayout;
import net.minecraft.client.gui.font.FontSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Any font set reload or close makes every kept layout stale. */
@Mixin(FontSet.class)
public abstract class FontSetLayoutMixin {
    @Inject(method = {"reload(Ljava/util/List;Ljava/util/Set;)V", "reload(Ljava/util/Set;)V", "close"}, at = @At("HEAD"))
    private void antimatter$layoutReset(CallbackInfo ci) {
        TextLayout.generation++;
    }
}
