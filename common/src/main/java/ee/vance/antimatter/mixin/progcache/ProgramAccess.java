package ee.vance.antimatter.mixin.progcache;

import com.mojang.blaze3d.shaders.Program;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Program.class)
public interface ProgramAccess {
    @Invoker("getId")
    int antimatter$id();
}
