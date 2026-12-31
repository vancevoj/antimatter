package ee.vance.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.util.Util;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.List;

/** {@link Occlusion} on the game's Vulkan device. */
final class VulkanCard implements Occlusion.Card {
    private static final int BUFFERS = 7;
    private static final int SETS = 6; // two for every look: one look a frame, two frames on their way and one being made
    private static final int COMPUTE = VK12.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, WROTE = VK12.VK_ACCESS_SHADER_WRITE_BIT, READS = VK12.VK_ACCESS_SHADER_READ_BIT;
    private static final int DEPTH = VK12.VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT | VK12.VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT;
    private final VulkanCommandEncoder encoder = (VulkanCommandEncoder) ((FrontendCommandEncoder) RenderSystem.getDevice().createCommandEncoder()).backend();
    private final VulkanDevice device = encoder.device;
    private long setLayout, layout;
    private long[] sets = new long[0];
    /** The submit each set was last used for: one before the last may still be on its way. */
    private long[] usedFor = new long[0];
    private long[] programs;
    private int set = -1;
    /** What the present set shows. */
    private final GpuBuffer[] shown = new GpuBuffer[BUFFERS];
    private Object shownDepth;
    private String why = "on";
    private VkCommandBuffer c;
    private volatile int made;
    private volatile Throwable failed;
    /** The pass that goes on after the test, for the picture it was made for. */
    private VulkanGpuTextureView[] target;
    private long same, frame;
    private RenderPassDescriptor pass;

    @Override
    public boolean setUp() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var card = VkPhysicalDeviceProperties.malloc(stack);
            VK12.vkGetPhysicalDeviceProperties(device.vkDevice().getPhysicalDevice(), card);
            if (Integer.compareUnsigned(card.limits().maxPerStageDescriptorStorageBuffers(), BUFFERS) < 0 || card.limits().maxPushConstantsSize() < Occlusion.PUSH) {
                why = "this graphics card gives a shader too few buffers";
                return false;
            }
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var bindings = VkDescriptorSetLayoutBinding.calloc(BUFFERS + 1, stack);
            for (int i = 0; i <= BUFFERS; i++) bindings.get(i).binding(i).descriptorCount(1).stageFlags(VK12.VK_SHADER_STAGE_COMPUTE_BIT)
                    .descriptorType(i != Occlusion.DEPTH ? VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER : VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER);
            LongBuffer out = stack.callocLong(1);
            check(VK12.vkCreateDescriptorSetLayout(device.vkDevice(), VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(bindings), null, out));
            setLayout = out.get(0);
            var push = VkPushConstantRange.calloc(1, stack).stageFlags(VK12.VK_SHADER_STAGE_COMPUTE_BIT).size(Occlusion.PUSH);
            check(VK12.vkCreatePipelineLayout(device.vkDevice(), VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pSetLayouts(stack.longs(setLayout)).pPushConstantRanges(push), null, out));
            layout = out.get(0);
        }
        moreSets();
        Leftovers.later(this::free);
        return true;
    }

    private void moreSets() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer out = stack.callocLong(1);
            var sizes = VkDescriptorPoolSize.calloc(2, stack);
            sizes.get(0).type(VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(BUFFERS * SETS);
            sizes.get(1).type(VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(SETS);
            check(VK12.vkCreateDescriptorPool(device.vkDevice(), VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(SETS).pPoolSizes(sizes), null, out));
            long pool = out.get(0);
            Leftovers.later(() -> VK12.vkDestroyDescriptorPool(device.vkDevice(), pool, null));
            LongBuffer all = stack.callocLong(SETS), same = stack.callocLong(SETS);
            for (int i = 0; i < SETS; i++) same.put(i, setLayout);
            check(VK12.vkAllocateDescriptorSets(device.vkDevice(), VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().descriptorPool(pool).pSetLayouts(same), all));
            int had = sets.length;
            sets = Arrays.copyOf(sets, had + SETS);
            usedFor = Arrays.copyOf(usedFor, had + SETS);
            all.get(sets, had, SETS);
        }
    }

    /** The game quits and the card is done with everything. */
    private void free() {
        for (long t = System.nanoTime(); programs != null && made == 0 && failed == null && System.nanoTime() - t < 2_000_000_000L; ) Thread.onSpinWait(); // shaders still being made
        if (programs != null) for (long p : programs) VK12.vkDestroyPipeline(device.vkDevice(), p, null);
        if (target != null) VK12.vkDestroyFramebuffer(device.vkDevice(), frame, null);
        VK12.vkDestroyPipelineLayout(device.vkDevice(), layout, null);
        VK12.vkDestroyDescriptorSetLayout(device.vkDevice(), setLayout, null);
    }

    /** Making the shaders takes a few dozen milliseconds: not in the middle of a frame. */
    @Override
    public boolean make(String[] names, String[] sources) {
        if (failed != null) throw new IllegalStateException(failed);
        if (programs != null) return made == 1;
        long[] all = programs = new long[sources.length];
        Util.backgroundExecutor().execute(() -> {
            try {
                for (int i = 0; i < sources.length; i++) all[i] = pipeline(names[i], sources[i]);
                made = 1;
            } catch (Throwable t) {
                failed = t;
            }
        });
        return false;
    }

    @Override
    public String why() {
        return why;
    }

    private static void check(int result) {
        if (result != VK12.VK_SUCCESS) throw new IllegalStateException("Vulkan error " + result);
    }

    private long pipeline(String name, String source) {
        long options = Shaderc.shaderc_compile_options_initialize(), compiler = Shaderc.shaderc_compiler_initialize();
        Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_2);
        Shaderc.shaderc_compile_options_set_optimization_level(options, Shaderc.shaderc_optimization_level_performance);
        long result = Shaderc.shaderc_compile_into_spv(compiler, source, Shaderc.shaderc_compute_shader, "antimatter_" + name, "main", options);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success) {
                throw new IllegalStateException(Shaderc.shaderc_result_get_error_message(result));
            }
            LongBuffer out = stack.callocLong(1);
            check(VK12.vkCreateShaderModule(device.vkDevice(), VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(Shaderc.shaderc_result_get_bytes(result)), null, out));
            long module = out.get(0);
            var info = VkComputePipelineCreateInfo.calloc(1, stack).sType$Default().layout(layout);
            info.get(0).stage().sType$Default().stage(VK12.VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8("main"));
            check(VK12.vkCreateComputePipelines(device.vkDevice(), 0, info, null, out));
            VK12.vkDestroyShaderModule(device.vkDevice(), module, null);
            return out.get(0);
        } finally {
            Shaderc.shaderc_result_release(result);
            Shaderc.shaderc_compiler_release(compiler);
            Shaderc.shaderc_compile_options_release(options);
        }
    }

    @Override
    public void begin() {
        c = ((Occlusion.Encoder) encoder).antimatter$commands();
    }

    @Override
    public RenderPassDescriptor pass() {
        return ((Occlusion.Encoder) encoder).antimatter$pass();
    }

    /** The pass of a shader pack that is drawn instead of the game's. */
    private Occlusion.Picture other;

    @Override
    public void read(GpuBuffer from, long at, GpuBuffer to, long bytes) {
        stop(COMPUTE, WROTE, VK12.VK_PIPELINE_STAGE_TRANSFER_BIT, VK12.VK_ACCESS_TRANSFER_READ_BIT);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VK12.vkCmdCopyBuffer(c, ((VulkanGpuBuffer) from).vkBuffer(), ((VulkanGpuBuffer) to).vkBuffer(), VkBufferCopy.calloc(1, stack).srcOffset(at).size(bytes));
        }
        stop(VK12.VK_PIPELINE_STAGE_TRANSFER_BIT, VK12.VK_ACCESS_TRANSFER_WRITE_BIT, VK12.VK_PIPELINE_STAGE_HOST_BIT, VK12.VK_ACCESS_HOST_READ_BIT);
    }

    @Override
    public boolean counted() {
        // Mesa's software driver keeps the count for the draws that follow, so the last of the water was missing.
        return device.enabledFeatures.contains(CountedDraws.FEATURE) && RenderSystem.getDevice().getDeviceInfo().type() != DeviceType.CPU;
    }

    @Override
    public void clear(GpuBuffer b, int from, int bytes) {
        VK12.vkCmdFillBuffer(c, ((VulkanGpuBuffer) b).vkBuffer(), from, bytes, 0);
        stop(VK12.VK_PIPELINE_STAGE_TRANSFER_BIT, VK12.VK_ACCESS_TRANSFER_WRITE_BIT, COMPUTE, READS | WROTE);
    }

    @Override
    public void counts(GpuBuffer commands, Long2IntOpenHashMap places, GpuBuffer numbers) {
        CountedDraws.set(commands == null ? 0 : ((VulkanGpuBuffer) commands).vkBuffer(), places, commands == null ? 0 : ((VulkanGpuBuffer) numbers).vkBuffer());
    }

    /** The pass that goes on with a picture instead of beginning it, kept as long as the picture is the same. */
    @Override
    public void again(RenderPassDescriptor p) {
        pass = p;
        other = Occlusion.picture;
        if (other != null) return;
        var all = p.attachments();
        if (p.layout().subpasses().size() != 1) throw new Occlusion.Aside("the picture is drawn in several parts");
        for (var a : all) if (!a.store()) throw new Occlusion.Aside("a part of the picture is not kept");
        boolean known = target != null && target.length == all.size();
        for (int i = 0; known && i < target.length; i++) known = target[i] == all.get(i).textureView();
        if (known) return;
        if (target != null) {
            long old = frame;
            target = null;
            encoder.queueForDestroy(() -> VK12.vkDestroyFramebuffer(device.vkDevice(), old, null));
        }
        List<RenderPassDescriptor.Attachment> kept = all.stream().map(a -> new RenderPassDescriptor.Attachment(a.textureView(), true, a.store(), null)).toList();
        same = device.renderpassCache().getRenderPass(p.layout(), kept);
        VulkanGpuTextureView[] views = new VulkanGpuTextureView[kept.size()];
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer handles = stack.callocLong(views.length), out = stack.callocLong(1);
            for (int i = 0; i < views.length; i++) handles.put(i, (views[i] = (VulkanGpuTextureView) all.get(i).textureView()).vkImageView());
            check(VK12.vkCreateFramebuffer(device.vkDevice(), VkFramebufferCreateInfo.calloc(stack).sType$Default().renderPass(same).pAttachments(handles).width(views[0].getWidth(0)).height(views[0].getHeight(0)).layers(1), null, out));
            frame = out.get(0);
        }
        target = views;
    }

    @Override
    public void leave() {
        c = encoder.currentCommandBuffer;
        Barriers.raw = true; // what follows writes buffers nobody marks
        if (other != null) other.end();
        else try (MemoryStack stack = MemoryStack.stackPush()) {
            VK12.vkCmdEndRenderPass2(c, VkSubpassEndInfo.calloc(stack).sType$Default());
        }
        GpuPasses.mark("Look: ready to read");
        stop(DEPTH, VK12.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT, COMPUTE, READS);
    }

    @Override
    public void enter() {
        stop(COMPUTE | VK12.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | DEPTH, WROTE | VK12.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK12.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT,
                VK12.VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT | VK12.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | DEPTH,
                VK12.VK_ACCESS_INDIRECT_COMMAND_READ_BIT | VK12.VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK12.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT
                        | VK12.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK12.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
        if (other != null) other.resume();
        else try (MemoryStack stack = MemoryStack.stackPush()) {
            // The same picture goes on: viewport, scissor and pipelines stay bound.
            VkRenderPassBeginInfo go = VkRenderPassBeginInfo.calloc(stack).sType$Default().renderPass(same).framebuffer(frame);
            go.renderArea().offset().set(pass.renderArea().x(), pass.renderArea().y());
            go.renderArea().extent().set(pass.renderArea().width(), pass.renderArea().height());
            VK12.vkCmdBeginRenderPass2(c, go, VkSubpassBeginInfo.calloc(stack).sType$Default().contents(VK12.VK_SUBPASS_CONTENTS_INLINE));
        }
        GpuPasses.mark("Look: land again");
        pass = null;
        other = null;
    }

    /** Another set whenever something in it changes: the one before may still be read by commands on their way. */
    @Override
    public void bind(GpuBuffer[] all, GpuTextureView depth) {
        long now = encoder.currentSubmitIndex;
        Object picture = other != null ? other : depth;
        boolean known = set >= 0 && other == null && (depth == null || depth == shownDepth);
        for (int i = 0; known && i < BUFFERS; i++) known = all[i] == shown[i];
        if (known) { // nothing in it changes: it may be used again although the card still reads it
            usedFor[set] = now;
            return;
        }
        System.arraycopy(all, 0, shown, 0, BUFFERS);
        shownDepth = picture;
        set = (set + 1) % sets.length;
        if (usedFor[set] > now - 2) { // more looks than one a frame: somebody draws the world several times
            set = sets.length;
            moreSets();
        }
        usedFor[set] = now;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var writes = VkWriteDescriptorSet.calloc(depth == null ? BUFFERS : BUFFERS + 1, stack);
            for (int i = 0; i < BUFFERS; i++) {
                var info = VkDescriptorBufferInfo.calloc(1, stack).buffer(((VulkanGpuBuffer) all[i]).vkBuffer()).range(VK12.VK_WHOLE_SIZE);
                writes.get(i).sType$Default().dstSet(sets[set]).dstBinding(i < Occlusion.DEPTH ? i : i + 1).descriptorCount(1).descriptorType(VK12.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).pBufferInfo(info);
            }
            if (depth != null) {
                long sampler = ((VulkanGpuSampler) RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)).vkSampler();
                var info = VkDescriptorImageInfo.calloc(1, stack).sampler(sampler).imageView(other != null ? other.depthView() : ((VulkanGpuTextureView) depth).vkImageView()).imageLayout(VK12.VK_IMAGE_LAYOUT_GENERAL);
                writes.get(BUFFERS).sType$Default().dstSet(sets[set]).dstBinding(Occlusion.DEPTH).descriptorCount(1).descriptorType(VK12.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(info);
            }
            VK12.vkUpdateDescriptorSets(device.vkDevice(), writes, null);
        }
    }

    @Override
    public void run(int program, ByteBuffer settings, int x, int y) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VK12.vkCmdPushConstants(c, layout, VK12.VK_SHADER_STAGE_COMPUTE_BIT, 0, settings);
            VK12.vkCmdBindPipeline(c, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, programs[program]);
            VK12.vkCmdBindDescriptorSets(c, VK12.VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, stack.longs(sets[set]), null);
            VK12.vkCmdDispatch(c, x, y, 1);
        }
    }

    @Override
    public void next() {
        stop(COMPUTE, WROTE, COMPUTE, READS);
    }

    @Override
    public void drawable() {
        stop(COMPUTE, WROTE, VK12.VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT | COMPUTE, VK12.VK_ACCESS_INDIRECT_COMMAND_READ_BIT | READS | WROTE);
    }

    private void stop(long fromStage, long wrote, long toStage, long reads) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var b = VkMemoryBarrier2.calloc(1, stack).sType$Default().srcStageMask(fromStage).srcAccessMask(wrote).dstStageMask(toStage).dstAccessMask(reads);
            KHRSynchronization2.vkCmdPipelineBarrier2KHR(c, VkDependencyInfo.calloc(stack).sType$Default().pMemoryBarriers(b));
        }
    }
}
