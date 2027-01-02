package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.gui.FontRenderer;
import rip.antimatter.gl.Tags;

@Mixin(EntityRenderer.class)
abstract class LabelGroup {
    @Inject(method="drawNameplate",at=@At(value="INVOKE",target="Lnet/minecraft/client/gui/FontRenderer;getStringWidth(Ljava/lang/String;)I",ordinal=0),require=0)
    private static void am$start(FontRenderer font,String text,float x,float y,float z,int shift,float yaw,float pitch,
                                 boolean front,boolean sneak,CallbackInfo ci) {
        if (Feature.TAG_BATCH.on()) Tags.begin(font.getStringWidth(text),shift);
    }
    @Inject(method="drawNameplate",at=@At("RETURN"))
    private static void am$stop(CallbackInfo ci) { Tags.end(); }
}
