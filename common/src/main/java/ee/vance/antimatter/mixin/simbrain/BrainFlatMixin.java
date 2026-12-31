package ee.vance.antimatter.mixin.simbrain;

import ee.vance.antimatter.sim.BrainFlat;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.schedule.Activity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** sim.brain: the priority, activity and behaviour maps walked as flat arrays in their own iteration order. */
@Mixin(Brain.class)
public abstract class BrainFlatMixin<E extends LivingEntity> {
    @Shadow
    @Final
    private Map<Integer, Map<Activity, Set<BehaviorControl<? super E>>>> availableBehaviorsByPriority;
    @Shadow
    @Final
    private Set<Activity> activeActivities;

    @Unique
    private Activity[] am$acts;
    @Unique
    private BehaviorControl<? super E>[][] am$behs;
    @Unique
    private boolean am$built;

    @Inject(method = "addActivityAndRemoveMemoriesWhenStopped", at = @At("HEAD"))
    private void am$changed(CallbackInfo ci) {
        this.am$built = false;
    }

    @Inject(method = "removeAllBehaviors", at = @At("HEAD"))
    private void am$cleared(CallbackInfo ci) {
        this.am$built = false;
    }

    @Unique
    @SuppressWarnings("unchecked")
    private void am$build() {
        List<Activity> acts = new ArrayList<>();
        List<BehaviorControl<? super E>[]> behs = new ArrayList<>();
        for (Map<Activity, Set<BehaviorControl<? super E>>> map : this.availableBehaviorsByPriority.values()) {
            for (Map.Entry<Activity, Set<BehaviorControl<? super E>>> entry : map.entrySet()) {
                acts.add(entry.getKey());
                behs.add(entry.getValue().toArray(new BehaviorControl[0]));
            }
        }
        this.am$acts = acts.toArray(new Activity[0]);
        this.am$behs = behs.toArray(new BehaviorControl[0][]);
        this.am$built = true;
        BrainFlat.builds++;
    }

    @Inject(method = "startEachNonRunningBehavior", at = @At("HEAD"), cancellable = true)
    private void am$start(ServerLevel level, E entity, CallbackInfo ci) {
        if (!BrainFlat.ready()) {
            return;
        }
        if (!this.am$built) {
            this.am$build();
        }
        long i = level.getGameTime();
        Activity[] acts = this.am$acts;
        BehaviorControl<? super E>[][] behs = this.am$behs;
        for (int g = 0; g < acts.length; g++) {
            if (this.activeActivities.contains(acts[g])) {
                for (BehaviorControl<? super E> b : behs[g]) {
                    if (b.getStatus() == Behavior.Status.STOPPED) {
                        b.tryStart(level, entity, i);
                    }
                }
            }
        }
        ci.cancel();
    }

    @Inject(method = "getRunningBehaviors", at = @At("HEAD"), cancellable = true)
    private void am$running(CallbackInfoReturnable<List<BehaviorControl<? super E>>> cir) {
        if (!BrainFlat.ready()) {
            return;
        }
        if (!this.am$built) {
            this.am$build();
        }
        List<BehaviorControl<? super E>> list = new ObjectArrayList<>();
        for (BehaviorControl<? super E>[] group : this.am$behs) {
            for (BehaviorControl<? super E> b : group) {
                if (b.getStatus() == Behavior.Status.RUNNING) {
                    list.add(b);
                }
            }
        }
        cir.setReturnValue(list);
    }
}
