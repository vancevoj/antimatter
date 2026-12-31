package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.*;
import net.minecraft.client.renderer.vertex.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(VertexFormat.class)
abstract class VertexFormatMixin implements Formats.Has {
    @Unique private Layout am$layout;

    @Override public Layout am$layout() {
        Layout l = am$layout;
        return l != null ? l : (am$layout = Formats.of((VertexFormat) (Object) this));
    }

    @Inject(method = "addElement", at = @At("HEAD")) private void am$added(VertexFormatElement e, CallbackInfoReturnable<VertexFormat> ci) { am$layout = null; }
    @Inject(method = "clear", at = @At("HEAD")) private void am$cleared(CallbackInfo ci) { am$layout = null; }
}
