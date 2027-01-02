package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.entity.Render;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.entity.Entity;
import rip.antimatter.gl.Tags;

@Mixin(Render.class)
abstract class LabelGroup {
    @Inject(method="renderLivingLabel",at=@At(value="INVOKE",target="Lnet/minecraft/client/gui/FontRenderer;getStringWidth(Ljava/lang/String;)I",ordinal=0),require=0)
    private void am$start(Entity entity, String text, double x, double y, double z, int range, CallbackInfo ci) {
        if (Feature.TAG_BATCH.on())
            Tags.begin(((Render<?>) (Object) this).getFontRendererFromRenderManager().getStringWidth(text),
                    "deadmau5".equals(text) ? -10 : 0);
    }

    @Inject(method="renderLivingLabel",at=@At("RETURN"))
    private void am$stop(CallbackInfo ci) { Tags.end(); }
}
