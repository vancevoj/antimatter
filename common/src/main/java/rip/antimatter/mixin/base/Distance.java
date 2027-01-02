package rip.antimatter.mixin.base;

import rip.antimatter.visual.Effects;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(Entity.class)
abstract class Distance {
    @Redirect(method = "isInRangeToRenderDist", at = @At(value = "FIELD", target = "Lnet/minecraft/entity/Entity;renderDistanceWeight:D"))
    private double am$entities(Entity entity) { return Effects.distance(entity.renderDistanceWeight); }
}
