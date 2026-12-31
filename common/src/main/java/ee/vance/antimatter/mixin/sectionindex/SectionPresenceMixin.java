package ee.vance.antimatter.mixin.sectionindex;

import ee.vance.antimatter.sim.EntityPresence;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntitySection.class)
public abstract class SectionPresenceMixin implements EntityPresence.Member {
    @Unique private EntityPresence antimatter$presence;
    @Unique private long antimatter$area;

    @Override
    public void antimatter$observe(EntityPresence owner, long bit) {
        antimatter$presence = owner;
        antimatter$area = bit;
    }

    @Inject(method = "add", at = @At("HEAD"))
    private void antimatter$enter(EntityAccess entity, CallbackInfo ci) {
        if (antimatter$presence != null) antimatter$presence.adding(entity, antimatter$area);
    }
}
