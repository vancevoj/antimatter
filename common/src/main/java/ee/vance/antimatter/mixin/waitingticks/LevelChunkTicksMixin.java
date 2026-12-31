package ee.vance.antimatter.mixin.waitingticks;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.core.Feature;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * New land leaves about a hundred water and lava blocks per chunk that wait for their first tick, and most chunks in view
 * never tick. Each of them was held twice, once as it is saved and once more in a table of what is scheduled where. That
 * table is made when something first asks it, or when the chunk begins to tick.
 */
@Mixin(LevelChunkTicks.class)
public abstract class LevelChunkTicksMixin<T> {
    @Shadow private List<SavedTick<T>> pendingTicks;
    @Shadow @Final private Set<ScheduledTick<?>> ticksPerPosition;
    /** The table does not know the waiting ticks yet. Nothing else is in it then: every way in asks for it first. */
    @Unique private boolean antimatter$later;

    @ModifyExpressionValue(method = "<init>(Ljava/util/List;)V", at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private Iterator<SavedTick<T>> antimatter$wait(Iterator<SavedTick<T>> ticks) {
        if (!Feature.MEM_TICKS.on() || !ticks.hasNext()) return ticks;
        antimatter$later = true;
        return Collections.emptyIterator();
    }

    @Unique
    private void antimatter$now() {
        antimatter$later = false;
        for (SavedTick<T> t : pendingTicks) ticksPerPosition.add(ScheduledTick.probe(t.type(), t.pos()));
    }

    @Inject(method = "schedule", at = @At("HEAD"))
    private void antimatter$schedule(ScheduledTick<T> tick, CallbackInfo ci) {
        if (antimatter$later) antimatter$now();
    }

    @Inject(method = "hasScheduledTick", at = @At("HEAD"))
    private void antimatter$has(net.minecraft.core.BlockPos pos, T type, CallbackInfoReturnable<Boolean> cir) {
        if (antimatter$later) antimatter$now();
    }

    @Inject(method = "unpack", at = @At("HEAD"))
    private void antimatter$unpack(long currentTick, CallbackInfo ci) {
        if (antimatter$later) antimatter$now();
    }
}
