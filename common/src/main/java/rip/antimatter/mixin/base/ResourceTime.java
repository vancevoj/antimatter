package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.probe.Timeline;
import net.minecraft.client.resources.*;

@Mixin(SimpleReloadableResourceManager.class)
abstract class ResourceTime {
    @Redirect(method={"registerReloadListener","notifyReloadListeners"},at=@At(value="INVOKE",
            target="Lnet/minecraft/client/resources/IResourceManagerReloadListener;onResourceManagerReload(Lnet/minecraft/client/resources/IResourceManager;)V"),require=0)
    private void am$listener(IResourceManagerReloadListener listener,IResourceManager resources) {
        if (!Feature.BOOT_PROBE.on()) { listener.onResourceManagerReload(resources); return; }
        long start=System.nanoTime();
        try { listener.onResourceManagerReload(resources); }
        finally { Timeline.listener(listener,start); }
    }
}
