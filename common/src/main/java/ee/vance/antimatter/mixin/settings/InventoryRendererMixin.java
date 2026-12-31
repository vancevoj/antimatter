package ee.vance.antimatter.mixin.settings;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.client.InventoryBlur;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.frame.FrameTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class InventoryRendererMixin implements InventoryBlur.Renderer {
    @Shadow private PostChain blurEffect;
    @Shadow @Final Minecraft minecraft;
    @Unique private final InventoryBlur.Frame antimatter$inventoryFrame = new InventoryBlur.Frame();

    /** Only mark an actual blur. A normal menu with radius zero never sets this uniform. */
    @Inject(method = "processBlurEffect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/PostChain;setUniform(Ljava/lang/String;F)V"))
    private void antimatter$menuBlurred(float partialTick, CallbackInfo ci) {
        if (Config.inventoryBlur != 0) antimatter$inventoryFrame.claim(FrameTimeline.frameIndex());
    }

    @Override
    public void antimatter$blurInventory(int radius, float partialTick) {
        if (blurEffect == null || !antimatter$inventoryFrame.claim(FrameTimeline.frameIndex())) return;
        try {
            // Match NeoForge's menu depth handling. Let the next normal menu set its own radius as usual.
            RenderSystem.disableDepthTest();
            try {
                blurEffect.setUniform("Radius", radius);
                blurEffect.process(partialTick);
            } finally {
                minecraft.getMainRenderTarget().bindWrite(false);
                RenderSystem.enableDepthTest();
            }
        } catch (Throwable t) {
            // The live slider has no feature switch. Keep a failure local to the inventory for this session.
            antimatter$inventoryFrame.disable();
            Log.error("Inventory blur disabled for this session.", t);
        }
    }
}
