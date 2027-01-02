package rip.antimatter.modern;

import com.mojang.renderpearl.backend.api.BackendRenderPipeline.CreateInfo;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Feature;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Drawing says a lot again that the graphics card knows already: the same pipeline, the same buffers, a new set of
 * bindings with the contents of the last one. Such calls are left out (mixin/vulkan/FrontPassMixin, BackPassMixin).
 */
public final class Repeats {
    /** A pipeline that knows which others take its bindings as they are. */
    public interface Layout {
        int antimatter$layout();
    }

    private static final Map<Object, Integer> LAYOUTS = new HashMap<>();
    /** What was left out: pipelines, sets of bindings, buffers. For /antimatter render. */
    public static long pipelines, sets, buffers, asked;

    /** Whether a tool that reads the names of passes and buffers may be there. Read once: beginnings and ends of groups belong together. */
    public static boolean named = !Feature.FEWER_CALLS.on()
            || System.getenv().keySet().stream().anyMatch(k -> k.startsWith("ENABLE_VULKAN_RENDERDOC") || k.startsWith("RENDERDOC_") || k.startsWith("NSIGHT") || k.startsWith("NVTX") || k.equals("VK_INSTANCE_LAYERS") || k.equals("VK_LOADER_LAYERS_ENABLE"));

    private Repeats() {
    }

    public static boolean on() {
        return Feature.FEWER_CALLS.on() && !ShaderBridge.packActive();
    }

    /** One number per kind of layout: the same bindings of the same types, the same room for constants. */
    public static synchronized int layout(CreateInfo info) {
        List<Object> key = new ArrayList<>();
        key.add(info.pushConstantsSize());
        for (com.mojang.renderpearl.api.pipeline.BindGroupLayout.UniformDescription u : info.uniforms()) {
            key.add(u.name());
            key.add(u.type());
            key.add(u.gpuFormat() == null ? "" : u.gpuFormat());
        }
        return LAYOUTS.computeIfAbsent(key, k -> LAYOUTS.size() + 1);
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Repeated graphics calls left out: %d pipelines, %d of %d sets of bindings, %d buffers", pipelines, sets, asked, buffers);
    }
}
