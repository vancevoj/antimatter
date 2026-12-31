package ee.vance.antimatter.mixin.simpoi;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.sim.PoiWalk;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/** sim.poi: the search in a square walks the sections that exist (PoiWalk). */
@Mixin(PoiManager.class)
public abstract class PoiManagerMixin {
    @Inject(method = "getInSquare", at = @At("HEAD"), cancellable = true)
    private void am$walk(Predicate<Holder<PoiType>> type, BlockPos center, int radius, PoiManager.Occupancy occupancy, CallbackInfoReturnable<Stream<PoiRecord>> cir) {
        if (Feature.SIM_POI.on()) cir.setReturnValue(StreamSupport.stream(new PoiWalk((PoiWalk.Columns) this, type, center, radius, occupancy), false));
    }
}
