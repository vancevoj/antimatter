package ee.vance.antimatter.mixin.sectionbuffers;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.join.LayerMap;
import ee.vance.antimatter.join.SectionBuffers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

import java.util.Collection;
import java.util.Map;
import java.util.stream.Collector;
import java.util.stream.Stream;

/** Defer the original Java collector. The graphics constructors and all their hooks are untouched. */
@Mixin(RenderSection.class)
abstract class SectionFactoryMixin implements SectionBuffers.Slot {
    @Shadow @Final private Map<RenderType, VertexBuffer> buffers;
    @Unique private LayerMap<RenderType, VertexBuffer> antimatter$map;

    @Override
    public LayerMap<RenderType, VertexBuffer> antimatter$layers() {
        return buffers == antimatter$map ? antimatter$map : null;
    }

    @WrapOperation(method = "<init>",
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderType;chunkBufferLayers()Ljava/util/List;")),
            at = @At(value = "INVOKE", remap = false, ordinal = 0,
                    target = "Ljava/util/stream/Stream;collect(Ljava/util/stream/Collector;)Ljava/lang/Object;"))
    @SuppressWarnings("unchecked")
    private Object antimatter$collect(Stream<RenderType> source, Collector<?, ?, ?> collector, Operation<Object> original) {
        SectionBuffers view = SectionBuffers.current();
        if (view == null) {
            return original.call(source, collector);
        }
        antimatter$map = view.reserve((RenderSection) (Object) this,
                () -> (Map<RenderType, VertexBuffer>) original.call(source, collector));
        return antimatter$map;
    }

    /** Both synchronous and asynchronous rebuilds prepare a nonempty region here, before scheduling a worker. */
    @ModifyExpressionValue(method = "createCompileTask", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/RenderRegionCache;createRegion(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/client/renderer/chunk/RenderChunkRegion;"))
    private RenderChunkRegion antimatter$prepare(RenderChunkRegion region) {
        if (region != null && antimatter$map != null) {
            antimatter$map.prepare();
        }
        return region;
    }

    @WrapOperation(method = "releaseBuffers", at = @At(value = "INVOKE", remap = false,
            target = "Ljava/util/Map;values()Ljava/util/Collection;"))
    private Collection<VertexBuffer> antimatter$release(Map<RenderType, VertexBuffer> map, Operation<Collection<VertexBuffer>> original) {
        return map == antimatter$map ? antimatter$map.forRelease() : original.call(map);
    }
}
