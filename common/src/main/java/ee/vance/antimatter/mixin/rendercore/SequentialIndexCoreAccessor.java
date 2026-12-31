package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Capacity of vanilla's shared sequential index buffer (the render core's spike log notes when it grows). */
@Mixin(value = RenderSystem.AutoStorageIndexBuffer.class, remap = false)
public interface SequentialIndexCoreAccessor {
    @Accessor("indexCount")
    int antimatter$indexCount();
}
