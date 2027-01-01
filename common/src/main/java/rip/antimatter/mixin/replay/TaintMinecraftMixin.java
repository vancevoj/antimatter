package rip.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import rip.antimatter.replay.Site;
import rip.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/** Sentinel: the camera entity. */
@Mixin(Minecraft.class)
public abstract class TaintMinecraftMixin {
    @ModifyReturnValue(require = 0, method = "getCameraEntity", at = @At("RETURN"))
    private Entity antimatter$mccameraentity(Entity v) {
        if (Taint.on) {
            Taint.read(Site.MC_CAMERA_ENTITY, (Object) this, null, v);
        }
        return v;
    }
}
