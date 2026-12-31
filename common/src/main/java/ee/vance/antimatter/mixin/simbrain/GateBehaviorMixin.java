package ee.vance.antimatter.mixin.simbrain;

import ee.vance.antimatter.sim.BrainFlat;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.GateBehavior;
import net.minecraft.world.entity.ai.behavior.ShufflingList;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

/** sim.brain: a group of behaviours is started, ticked and stopped by plain loops over its list instead of five streams a tick. */
@Mixin(GateBehavior.class)
public abstract class GateBehaviorMixin<E extends LivingEntity> {
    @Shadow @Final private Set<MemoryModuleType<?>> exitErasedMemories;
    @Shadow @Final private GateBehavior.OrderPolicy orderPolicy;
    @Shadow @Final private GateBehavior.RunningPolicy runningPolicy;
    @Shadow @Final private ShufflingList<BehaviorControl<? super E>> behaviors;
    @Shadow private Behavior.Status status;

    @Shadow
    protected abstract boolean hasRequiredMemories(E body);

    @Shadow
    public abstract void doStop(ServerLevel level, E body, long timestamp);

    @Inject(method = "tryStart", at = @At("HEAD"), cancellable = true)
    private void am$start(ServerLevel level, E body, long timestamp, CallbackInfoReturnable<Boolean> cir) {
        boolean one = this.runningPolicy == GateBehavior.RunningPolicy.RUN_ONE;
        if (!BrainFlat.ready() || !one && this.runningPolicy != GateBehavior.RunningPolicy.TRY_ALL) return;
        boolean starts = this.hasRequiredMemories(body);
        cir.setReturnValue(starts);
        if (!starts) return;
        this.status = Behavior.Status.RUNNING;
        this.orderPolicy.apply(this.behaviors);
        List<ShufflingList.WeightedEntry<BehaviorControl<? super E>>> all = this.behaviors.entries;
        for (int i = 0, n = all.size(); i < n; i++) {
            BehaviorControl<? super E> b = all.get(i).getData();
            if (b.getStatus() == Behavior.Status.STOPPED && b.tryStart(level, body, timestamp) && one) return;
        }
    }

    @Inject(method = "tickOrStop", at = @At("HEAD"), cancellable = true)
    private void am$tick(ServerLevel level, E body, long timestamp, CallbackInfo ci) {
        if (!BrainFlat.ready()) return;
        ci.cancel();
        List<ShufflingList.WeightedEntry<BehaviorControl<? super E>>> all = this.behaviors.entries;
        for (int i = 0, n = all.size(); i < n; i++) {
            BehaviorControl<? super E> b = all.get(i).getData();
            if (b.getStatus() == Behavior.Status.RUNNING) b.tickOrStop(level, body, timestamp);
        }
        for (int i = 0, n = all.size(); i < n; i++) {
            if (all.get(i).getData().getStatus() == Behavior.Status.RUNNING) return;
        }
        this.doStop(level, body, timestamp);
    }

    @Inject(method = "doStop", at = @At("HEAD"), cancellable = true)
    private void am$stop(ServerLevel level, E body, long timestamp, CallbackInfo ci) {
        if (!BrainFlat.ready()) return;
        ci.cancel();
        this.status = Behavior.Status.STOPPED;
        List<ShufflingList.WeightedEntry<BehaviorControl<? super E>>> all = this.behaviors.entries;
        for (int i = 0, n = all.size(); i < n; i++) {
            BehaviorControl<? super E> b = all.get(i).getData();
            if (b.getStatus() == Behavior.Status.RUNNING) b.doStop(level, body, timestamp);
        }
        for (MemoryModuleType<?> memory : this.exitErasedMemories) body.getBrain().eraseMemory(memory);
    }
}
