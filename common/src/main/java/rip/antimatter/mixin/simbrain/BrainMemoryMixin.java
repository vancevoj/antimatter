package rip.antimatter.mixin.simbrain;

import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import rip.antimatter.sim.Minds;

import java.util.Map;
import java.util.Optional;

/** The workplace a brain remembers, asked without a wrapper around the answer. */
@Mixin(Brain.class)
public abstract class BrainMemoryMixin implements Minds.JobSite {
    @Shadow @Final private Map<MemoryModuleType<?>, Optional<? extends ExpirableValue<?>>> memories;

    @Override
    public GlobalPos am$jobSite() {
        Optional<? extends ExpirableValue<?>> job = memories.get(MemoryModuleType.JOB_SITE);
        return job == null || job.isEmpty() ? null : (GlobalPos) job.get().getValue();
    }
}
