package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.WorldSettings;

@Mixin(IntegratedServer.class)
abstract class WorldOpen {
    @Shadow @Final private WorldSettings theWorldSettings;
    @Inject(method="loadAllWorlds",at=@At("HEAD"))
    private void am$search(CallbackInfo ci) {
        rip.antimatter.land.Rings.begin(theWorldSettings);
    }
}
