package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Minecraft.class)
abstract class LocalOpening {
    @Inject(method="launchIntegratedServer",at=@At("HEAD"))
    private void am$prepare(String save,String title,net.minecraft.world.WorldSettings settings,CallbackInfo ci) {
        rip.antimatter.early.LocalJoin.opening();
        if (settings!=null) rip.antimatter.land.Rings.begin(settings);
    }

    @Redirect(method="launchIntegratedServer",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/storage/ISaveHandler;loadWorldInfo()Lnet/minecraft/world/storage/WorldInfo;"),require=0)
    private net.minecraft.world.storage.WorldInfo am$start(net.minecraft.world.storage.ISaveHandler save) {
        net.minecraft.world.storage.WorldInfo info=save.loadWorldInfo();
        if (info!=null && Feature.JOIN_RINGS.on()) rip.antimatter.land.Rings.begin(new net.minecraft.world.WorldSettings(info));
        return info;
    }
}
