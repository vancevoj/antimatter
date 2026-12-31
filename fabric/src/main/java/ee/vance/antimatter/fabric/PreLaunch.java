package ee.vance.antimatter.fabric;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.VanillaPackResourcesBuilder;

/** Fabric's loader does not read a mod's texts and shaders by itself: they join the game's own resources. */
public final class PreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        ee.vance.antimatter.boot.BootClock.mark("main");
        var before = VanillaPackResourcesBuilder.developmentConfig;
        VanillaPackResourcesBuilder.developmentConfig = b -> {
            before.accept(b);
            for (String id : new String[]{"antimatter", "antimatter_shaders"}) {
                FabricLoader.getInstance().getModContainer(id).flatMap(m -> m.findPath("assets")).ifPresent(p -> b.pushAssetPath(PackType.CLIENT_RESOURCES, p).exposeNamespace(id));
            }
        };
    }
}
