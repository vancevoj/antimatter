package ee.vance.antimatter.mixin.mesher;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets a failed fast compile drop the bytes it wrote but never built, so vanilla's retry starts clean. */
@Mixin(ByteBufferBuilder.class)
public interface ByteBufferBuilderAccess {
    @Accessor("writeOffset")
    int antimatter$writeOffset();

    @Accessor("writeOffset")
    void antimatter$writeOffset(int v);

    @Accessor("nextResultOffset")
    int antimatter$nextResultOffset();
}
