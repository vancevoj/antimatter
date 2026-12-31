package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.shaders.Program;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The GL shader object of a vanilla shader stage (the render core reads its source once). */
@Mixin(value = Program.class, remap = false)
public interface ProgramCoreAccessor {
    @Invoker("getId")
    int antimatter$id();
}
