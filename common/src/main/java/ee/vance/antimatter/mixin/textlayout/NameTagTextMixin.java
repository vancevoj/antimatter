package ee.vance.antimatter.mixin.textlayout;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.modern.TextCache;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A name over a head is put in order and measured once, not in every frame. */
@Mixin(SubmitNodeCollection.class)
abstract class NameTagTextMixin {
    @WrapOperation(method = "submitNameTag", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font;width(Lnet/minecraft/network/chat/FormattedText;)I"))
    private int antimatter$width(Font font, FormattedText text, Operation<Integer> game, @Share("name") LocalRef<TextCache.Name> name) {
        if (!TextCache.on() || !(text instanceof Component c) || !RenderSystem.isOnRenderThread()) return game.call(font, text);
        TextCache.Name n = TextCache.name(font, c);
        name.set(n);
        return n.width();
    }

    @WrapOperation(method = "submitNameTag", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/Component;getVisualOrderText()Lnet/minecraft/util/FormattedCharSequence;"))
    private FormattedCharSequence antimatter$line(Component text, Operation<FormattedCharSequence> game, @Share("name") LocalRef<TextCache.Name> name) {
        TextCache.Name n = name.get();
        return n != null ? n.line() : game.call(text);
    }
}
