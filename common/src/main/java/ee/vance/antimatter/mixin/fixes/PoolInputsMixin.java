package ee.vance.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.vulkan.DescriptorPool;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Improved transparency reads its own picture while it draws it (input attachments), but the game never asks for room for
 * that kind of binding. Most drivers do not mind; one that counts strictly answers "out of memory", and the game ends.
 */
@Mixin(DescriptorPool.class)
abstract class PoolInputsMixin {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/VkDescriptorPoolSize;calloc(ILorg/lwjgl/system/MemoryStack;)Lorg/lwjgl/vulkan/VkDescriptorPoolSize$Buffer;"))
    private VkDescriptorPoolSize.Buffer antimatter$room(int kinds, MemoryStack stack, Operation<VkDescriptorPoolSize.Buffer> make) {
        VkDescriptorPoolSize.Buffer sizes = make.call(kinds + 1, stack);
        sizes.get(kinds).type(VK12.VK_DESCRIPTOR_TYPE_INPUT_ATTACHMENT).descriptorCount(256);
        return sizes;
    }
}
