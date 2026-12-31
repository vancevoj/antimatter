package ee.vance.antimatter.mixin.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.gui.IconAtlas;
import ee.vance.antimatter.gui.IconDecorations;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** G1 entry: every GUI item icon (vanilla, JEI, EMI, AE2 and other screens) goes through this private renderItem. */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsMixin {
    @Shadow
    @Final
    private PoseStack pose;
    @Shadow
    @Final
    private MultiBufferSource.BufferSource bufferSource;
    @Shadow
    private boolean managed;

    @Inject(method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;IIII)V",
            at = @At("HEAD"), cancellable = true)
    private void antimatter$icon(LivingEntity entity, Level level, ItemStack stack, int x, int y, int seed, int guiOffset, CallbackInfo ci) {
        // While the two-phase load holds models back, the boot guard skips the item; looking its model up here
        // first would hit the not yet baked missing model and switch the atlas off for the session.
        if (stack.isEmpty() || !Feature.GUI_ATLAS.on() || ee.vance.antimatter.boot.Deferred.pending()
                || ee.vance.antimatter.boot.InstantHome.vanillaItems) {
            return;
        }
        try {
            if (IconAtlas.tryDraw((GuiGraphics) (Object) this, pose, bufferSource, managed, entity, level, stack, x, y, seed, guiOffset)) {
                ci.cancel();
            } else {
                IconAtlas.safeFlush(false);
            }
        } catch (Throwable t) {
            IconAtlas.fail(t);
        }
    }

    @Unique
    private boolean antimatter$deferring;

    @Inject(method = "renderItemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V",
            at = @At("HEAD"))
    private void antimatter$decorationsBegin(Font font, ItemStack stack, int x, int y, String text, CallbackInfo ci) {
        if (antimatter$deferring) {
            // The previous call threw before its RETURN (a mod's bar or count code; JEI and EMI catch and go on):
            // undo what its HEAD did, or this GuiGraphics stays managed and stops flushing for the rest of the frame.
            antimatter$deferring = false;
            managed = false;
            IconDecorations.clear();
        }
        if (managed || stack.isEmpty() || !Feature.GUI_ATLAS.on() || !IconAtlas.enabled) {
            return;
        }
        try {
            if (IconDecorations.begin(bufferSource, stack, pose.last().pose(), font, x, y, text)) {
                managed = true;
                antimatter$deferring = true;
            }
        } catch (Throwable t) {
            IconAtlas.fail(t);
        }
    }

    @Inject(method = "renderItemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V",
            at = @At("RETURN"))
    private void antimatter$decorationsEnd(Font font, ItemStack stack, int x, int y, String text, CallbackInfo ci) {
        if (!antimatter$deferring) {
            return;
        }
        antimatter$deferring = false;
        managed = false;
        boolean ok = false;
        try {
            ok = IconDecorations.end(bufferSource);
        } catch (Throwable t) {
            IconAtlas.fail(t);
        }
        if (!ok) {
            ((GuiGraphics) (Object) this).flush();
        }
    }

    @Inject(method = "flush", at = @At("HEAD"))
    private void antimatter$flush(CallbackInfo ci) {
        IconAtlas.safeFlush(false);
    }
}
