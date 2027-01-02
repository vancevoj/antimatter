package rip.antimatter.mixin.base;

import rip.antimatter.visual.Effects;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(RenderGlobal.class)
abstract class Distance {
    @ModifyArg(method = "setupTerrain", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;setRenderDistanceWeight(D)V"), index = 0)
    private double am$entities(double distance) { return Effects.distance(distance); }
}
