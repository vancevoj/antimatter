package ee.vance.antimatter.mixin.simbrain;

import ee.vance.antimatter.sim.BrainFlat;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.brain: a mob that wears and holds nothing has no enchantments to tick. */
@Mixin(EnchantmentHelper.class)
public abstract class BareEquipmentMixin {
    @Inject(method = "tickEffects", at = @At("HEAD"), cancellable = true)
    private static void am$bare(ServerLevel level, LivingEntity entity, CallbackInfo ci) {
        EntityEquipment e = entity.equipment;
        if (e.getClass() == EntityEquipment.class && (e.items.isEmpty() || e.isEmpty()) && BrainFlat.ready()) ci.cancel();
    }
}
