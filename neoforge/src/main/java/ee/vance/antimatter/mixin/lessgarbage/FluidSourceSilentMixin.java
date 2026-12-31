package ee.vance.antimatter.mixin.lessgarbage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.frame.CameraFog;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;

/**
 * frame.lessGarbage: while nothing listens to NeoForge's CreateFluidSourceEvent, a flowing fluid asks the fluid state
 * itself whether it becomes a source (the event's own default answer) instead of building and posting an event per
 * check (fluid spread in loaded and generated chunks: 2.2 MB/s on the server thread in flight).
 */
@Mixin(EventHooks.class)
public abstract class FluidSourceSilentMixin {
    @WrapMethod(method = "canCreateFluidSource", remap = false)
    private static boolean antimatter$fluidSource(Level level, BlockPos pos, BlockState state, Operation<Boolean> original) {
        if (CameraFog.fluidSourceSilent()) {
            return state.getFluidState().canConvertToSource(level, pos);
        }
        return original.call(level, pos, state);
    }
}
