package ee.vance.antimatter.fabric;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Solo;
import ee.vance.antimatter.plain.Plain;
import ee.vance.antimatter.start.Start;
import ee.vance.antimatter.start.StartAhead;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.VanillaPackResourcesBuilder;

import java.util.List;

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
        start();
    }

    /** The window opens here, before the game's own main method: with the title when Antimatter is alone, else with the logo until the other mods are ready. */
    private static void start() {
        // Ixeris draws in a thread of its own and claims the game's drawing for it; our window has claimed it for this one
        if (!Feature.BOOT_INSTANT.on() || FabricLoader.getInstance().isModLoaded("ixeris")) {
            StartAhead.forget(FabricLoader.getInstance().getConfigDir());
            return;
        }
        boolean alone = Solo.alone();
        String version = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        Start.begin(new Start.Plan(FabricLoader.getInstance().getLaunchArguments(false), FabricLoader.getInstance().getGameDir(), FabricLoader.getInstance().getConfigDir(), version, Plain.version(), null, !alone,
                List.of("Minecraft " + version + "{modded}"), List.of(), null, alone ? null : "Loading mods", null), alone ? StartAhead.game() : List.of());
        if (Start.on()) Between.mods();
    }
}
