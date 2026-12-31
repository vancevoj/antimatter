package ee.vance.antimatter.mixin.simbrain;

import ee.vance.antimatter.sim.BrainFlat;
import ee.vance.antimatter.sim.Minds;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.PoiCompetitorScan;
import net.minecraft.world.entity.ai.behavior.declarative.BehaviorBuilder;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;

/**
 * sim.brain: every villager with a job looks every tick whether another one nearby has the same workplace. The game walks a
 * stream of five steps over everybody in sight; here a loop asks for the workplace first, which nearly always ends it.
 */
@Mixin(PoiCompetitorScan.class)
public abstract class JobSiteMixin {
    @Shadow
    private static Villager selectWinner(Villager first, Villager second) {
        throw new AssertionError();
    }

    @Shadow
    private static boolean competesForSameJobsite(GlobalPos pos, Holder<PoiType> type, Villager other) {
        throw new AssertionError();
    }

    @Inject(method = "create", at = @At("HEAD"), cancellable = true)
    private static void am$create(CallbackInfoReturnable<BehaviorControl<Villager>> cir) {
        if (!BrainFlat.ready()) return;
        cir.setReturnValue(BehaviorBuilder.create(i -> i.group(i.present(MemoryModuleType.JOB_SITE), i.present(MemoryModuleType.NEAREST_LIVING_ENTITIES)).apply(i, (jobSite, nearest) -> (level, body, time) -> {
            GlobalPos pos = i.get(jobSite);
            Optional<Holder<PoiType>> type = level.getPoiManager().getType(pos.pos());
            if (type.isEmpty()) return true;
            Villager winner = body;
            List<LivingEntity> near = i.get(nearest);
            for (int k = 0, n = near.size(); k < n; k++) {
                if (near.get(k) instanceof Villager v && v != body && Minds.worksAt(v, pos) && v.isAlive() && competesForSameJobsite(pos, type.get(), v)) winner = selectWinner(winner, v);
            }
            return true;
        })));
    }
}
