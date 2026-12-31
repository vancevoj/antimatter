package ee.vance.antimatter.mixin.simbrain;

import ee.vance.antimatter.sim.BrainFlat;
import ee.vance.antimatter.sim.Minds;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemorySlot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** sim.brain: memories grow old in an array of their slots; a slot never leaves the map, new ones make a new array. */
@Mixin(Brain.class)
public abstract class BrainMemoryMixin implements Minds.JobSite {
    @Shadow @Final private Map<MemoryModuleType<?>, MemorySlot<?>> memories;
    @Unique private MemorySlot<?>[] am$slots;
    @Unique private MemorySlot<?> am$job;

    @Override
    public GlobalPos am$jobSite() {
        if (this.am$job == null) this.am$job = this.memories.get(MemoryModuleType.JOB_SITE);
        return this.am$job == null ? null : (GlobalPos) this.am$job.value();
    }

    @Inject(method = "forgetOutdatedMemories", at = @At("HEAD"), cancellable = true)
    private void am$forget(CallbackInfo ci) {
        if (!BrainFlat.ready()) return;
        ci.cancel();
        MemorySlot<?>[] slots = this.am$slots;
        if (slots == null || slots.length != this.memories.size()) this.am$slots = slots = this.memories.values().toArray(new MemorySlot<?>[0]);
        for (MemorySlot<?> slot : slots) slot.tick();
    }
}
