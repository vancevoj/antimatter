package ee.vance.antimatter.mixin.replay;

import com.mojang.blaze3d.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Raw vertex copy into a real BufferBuilder (CPU replay) and vertex counts during a capture. */
@Mixin(BufferBuilder.class)
public interface BufferBuilderAccess {
    @Invoker("beginVertex")
    long antimatter$beginVertex();

    @Accessor("elementsToFill")
    void antimatter$setElementsToFill(int mask);

    @Accessor("vertices")
    int antimatter$vertices();
}
