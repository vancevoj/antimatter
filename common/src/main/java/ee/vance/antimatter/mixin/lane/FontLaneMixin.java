package ee.vance.antimatter.mixin.lane;

import ee.vance.antimatter.lane.Lane;
import net.minecraft.client.gui.font.FontSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A character neither half has met before gets its place only while the other half does not look. */
@Mixin(FontSet.class)
public abstract class FontLaneMixin {
    @Inject(method = "computeGlyphInfo", at = @At("HEAD"))
    private void antimatter$join(int codepoint, CallbackInfoReturnable<?> ci) {
        Lane.join();
    }

    @Inject(method = {"reload(Ljava/util/List;Ljava/util/Set;)V", "reload(Ljava/util/Set;)V", "close"}, at = @At("HEAD"))
    private void antimatter$all(CallbackInfo ci) {
        Lane.join();
    }
}
