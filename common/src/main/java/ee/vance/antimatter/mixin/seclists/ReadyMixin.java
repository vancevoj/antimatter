package ee.vance.antimatter.mixin.seclists;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.Ready;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The question whether all chunks around a section are there, once per column until chunks change (see {@link Ready}). */
@Mixin(LevelExtractor.class)
abstract class ReadyMixin {
    @WrapOperation(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/SectionUpdateTracker;hasAllNeighbors(Lnet/minecraft/client/multiplayer/ClientLevel;J)Z"))
    private boolean antimatter$ready(SectionUpdateTracker tracker, ClientLevel level, long node, Operation<Boolean> original) {
        return Feature.SECTION_LISTS.on() ? Ready.column(level, node, () -> original.call(tracker, level, node)) : original.call(tracker, level, node);
    }
}
