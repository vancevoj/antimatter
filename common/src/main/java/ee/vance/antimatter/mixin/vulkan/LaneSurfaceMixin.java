package ee.vance.antimatter.mixin.vulkan;

import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSurface;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import ee.vance.antimatter.modern.QueueLane;
import ee.vance.antimatter.modern.QueueTimes;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkSemaphoreCreateInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.LongBuffer;

/** The window's images when another thread shows a frame and asks for the next image (QueueLane). */
@Mixin(VulkanGpuSurface.class)
abstract class LaneSurfaceMixin implements QueueLane.Surface {
    /** The next image: not asked for, the lane was told to ask for it. */
    @Unique private static final int NONE = 0, ASKED = 1;

    @Shadow @Final private VulkanDevice device;
    @Shadow @Final private long[] acquireSemaphores;
    @Shadow private int currentAcquireSemaphore;
    @Shadow private int currentImageIndex;
    @Shadow private SurfaceException eatenException;
    @Shadow private boolean swapchainSuboptimal;

    @Unique private int antimatter$next;
    @Unique private SurfaceException antimatter$failed;
    /** The present of this frame is on the lane, or there is nothing to present. */
    @Unique private boolean antimatter$handled;
    @Unique private boolean antimatter$drop;

    @Shadow
    public abstract void present();

    @Shadow
    public abstract void acquireNextTexture() throws SurfaceException;

    /**
     * A semaphore may be used again only when the graphics card is through with the frame that waited for it. The game
     * knows that of the frame before the last one by the time it asks for an image; the lane asks earlier and knows it of
     * the one before that.
     */
    @ModifyConstant(method = "<init>", constant = @Constant(intValue = 2, ordinal = 0))
    private static int antimatter$oneMore(int two) {
        return 3;
    }

    @Override
    public void antimatter$showAndNext() {
        antimatter$next = ASKED;
        present();
        if (swapchainSuboptimal && eatenException == null) return; // the window changed: the game sets the surface up anew first
        try {
            acquireNextTexture();
        } catch (SurfaceException e) {
            antimatter$failed = e;
        }
    }

    @Inject(method = "acquireNextTexture", at = @At("HEAD"), cancellable = true)
    private void antimatter$begin(CallbackInfo ci) throws SurfaceException {
        if (QueueLane.here()) return;
        if (QueueLane.begin()) {
            QueueTimes.begun();
            ci.cancel(); // looked at when the picture is copied
            return;
        }
        QueueLane.join();
        if (antimatter$next == NONE) return;
        SurfaceException e = antimatter$failed;
        antimatter$failed = null;
        if (e != null || currentImageIndex == -1) antimatter$next = NONE;
        if (e != null) throw e;
        if (currentImageIndex != -1) {
            QueueTimes.begun();
            ci.cancel();
        }
    }

    @Inject(method = "blitFromTexture", at = @At("HEAD"), cancellable = true)
    private void antimatter$copy(CommandEncoderBackend encoder, GpuTextureView view, CallbackInfo ci) {
        QueueLane.join();
        antimatter$next = NONE;
        SurfaceException e = antimatter$failed;
        antimatter$failed = null;
        if (e == null && currentImageIndex == -1) {
            try {
                acquireNextTexture();
            } catch (SurfaceException x) {
                e = x;
            }
        }
        if (e != null) { // no image for this frame: it is not shown, and the game hears of it when it asks for the next one
            eatenException = e;
            antimatter$handled = true;
            ci.cancel();
        }
    }

    @Inject(method = "blitFromTexture", at = @At("RETURN"))
    private void antimatter$copied(CommandEncoderBackend encoder, GpuTextureView view, CallbackInfo ci) {
        if (!antimatter$handled) QueueLane.picture(this);
    }

    @Inject(method = "present", at = @At("HEAD"), cancellable = true)
    private void antimatter$present(CallbackInfo ci) {
        if (QueueLane.here()) return;
        if (antimatter$handled || QueueLane.took(this)) ci.cancel();
        antimatter$handled = false;
    }

    // ---- the window changes or goes

    @Inject(method = "configure", at = @At("HEAD"))
    private void antimatter$configure(GpuSurface.Configuration config, CallbackInfo ci) {
        QueueLane.join();
        antimatter$drop = antimatter$next != NONE && antimatter$failed == null && currentImageIndex != -1;
        antimatter$next = NONE;
        antimatter$failed = null;
        currentImageIndex = -1;
        QueueLane.mode(config.presentMode(), device.getDeviceInfo().type());
    }

    /** The image asked for ahead went with the old images; what its semaphore still says would be wrong for the next one. */
    @Inject(method = "configure", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanGpuSurface;destroySwapchain()V", shift = At.Shift.AFTER))
    private void antimatter$forget(GpuSurface.Configuration config, CallbackInfo ci) {
        if (!antimatter$drop) return;
        antimatter$drop = false;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer out = stack.callocLong(1);
            VulkanUtils.crashIfFailure(device, VK12.vkCreateSemaphore(device.vkDevice(), VkSemaphoreCreateInfo.calloc(stack).sType$Default(), null, out), "Failed to create VkSemaphore(binary)");
            VK12.vkDestroySemaphore(device.vkDevice(), acquireSemaphores[currentAcquireSemaphore], null);
            acquireSemaphores[currentAcquireSemaphore] = out.get(0);
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$close(CallbackInfo ci) {
        QueueLane.join();
    }
}
