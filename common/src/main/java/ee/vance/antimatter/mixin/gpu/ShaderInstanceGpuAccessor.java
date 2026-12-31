package ee.vance.antimatter.mixin.gpu;

import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** GPU layer: the program vanilla's shader cache believes is bound (restored after our passes). Always applied. */
@Mixin(ShaderInstance.class)
public interface ShaderInstanceGpuAccessor {
    @Accessor("lastProgramId")
    static int antimatter$lastProgramId() {
        throw new AssertionError();
    }
}
