package rip.antimatter.mixin;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.HookAudit;
import rip.antimatter.core.Live;
import rip.antimatter.core.Log;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Skips a mixin group entirely when every feature that uses it is off, or when a mod that owns the same job is present.
 */
public final class AntimatterMixinPlugin implements IMixinConfigPlugin {
    private static final String PREFIX = "rip.antimatter.mixin.";

    /** Editions that patch the game ahead of time put in the hooks of everything a player can switch on later. */
    private static final boolean AHEAD = Boolean.getBoolean("antimatter.patch");
    private static final java.util.Set<Feature> PLAYER_SWITCHES = java.util.EnumSet.of(Feature.RENDER_SCALE, Feature.ANTI_ALIAS, Feature.FRAMEGEN, Feature.FAR_TERRAIN,
            Feature.TERRAIN_FOG_CULL, Feature.LEAF_CULL, Feature.ENTITY_CULL, Feature.TERRAIN_OCCLUSION, Feature.DH_LIGHTING, Feature.DH_BLEND, Feature.CAPE_PHYSICS);

    @Override
    public void onLoad(String mixinPackage) {
        if (org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().getSide() != org.spongepowered.asm.mixin.MixinEnvironment.Side.CLIENT) return;
        // For the player's game only. Every patch is listed under "client", so on a dedicated server none goes in, and nothing else starts either.
        if (!isClient()) {
            return;
        }
        Config.load(configDir());
        Compat.apply();
        rip.antimatter.core.Solo.decide(rip.antimatter.platform.Mods.ids());
        rip.antimatter.platform.Beside.apply();
        Feature.snapshotStart();
        rip.antimatter.boot.BootClock.mark("mixin.config");
        rip.antimatter.boot.cache.TransformFront.install();
        rip.antimatter.boot.cache.MixinPatchCheck.run();
    }

    static Path configDir() {
        try {
            return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
        } catch (Throwable t) {
            return Path.of("config");
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!mixinClassName.startsWith(PREFIX)) {
            return true;
        }
        if (rip.antimatter.platform.Beside.leavesOut(mixinClassName)) return false;
        String rest = mixinClassName.substring(PREFIX.length());
        int dot = rest.indexOf('.');
        if (dot < 0) {
            return true;
        }
        String group = rest.substring(0, dot);
        // Keep both the Options slot and the telemetry senders completely vanilla without the add-on.
        if (group.equals("shaderoptions")) return Compat.present("antimatter_shaders");
        // Immersive Portals has its own way out of that loop, in place of the whole method.
        if (rest.equals("fixes.FrustumOffsetMixin")) return !Compat.present("immersive_portals") && !Compat.present("immersive_portals_core");
        // Iris makes that room itself.
        if (rest.equals("fixes.TextureUnitsMixin")) return !Compat.present("iris");
        // Decided on the startup switches, never the live ones: Mixin asks when each target class loads, and a group
        // must be applied whole or not at all whatever happens to the switch in between.
        // Immersive Portals has its own way out of that loop, in place of the whole method.
        boolean anyFeature = false;
        for (Feature f : Feature.values()) {
            if (f.ownsGroup(group)) {
                anyFeature = true;
                if (f.onAtStart() || AHEAD && PLAYER_SWITCHES.contains(f) || Live.ready(f)) {
                    return true;
                }
            }
        }
        if (anyFeature) {
            Log.info("Mixin group '" + group + "' skipped (feature off): " + mixinClassName);
            return false;
        }
        return true;
    }

    static String groupOf(String mixinClassName) {
        if (!mixinClassName.startsWith(PREFIX)) {
            return null;
        }
        String rest = mixinClassName.substring(PREFIX.length());
        int dot = rest.indexOf('.');
        return dot < 0 ? null : rest.substring(0, dot);
    }

    static Feature[] featuresOf(String group) {
        List<Feature> out = new java.util.ArrayList<>();
        for (Feature f : Feature.values()) {
            if (f.ownsGroup(group)) {
                out.add(f);
            }
        }
        return out.toArray(new Feature[0]);
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    private static boolean isClient() {
        try {
            return net.neoforged.fml.loading.FMLLoader.getDist().isClient();
        } catch (Throwable t) {
            return true;
        }
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        String group = groupOf(mixinClassName);
        if (group != null && !group.equals("replay")) {
            // Every other group: a handler that did not land in its target turns the group's feature off (replay runs
            // its own, stricter check below).
            HookAudit.check(targetClassName, targetClass, mixinInfo.getClassNode(0), featuresOf(group));
        }
        if ("lightengine".equals(group) || "lightclient".equals(group)) {
            rip.antimatter.light.LightEngines.check(targetClassName, targetClass);
        }
        if (mixinClassName.startsWith(PREFIX + "replay.")) {
            rip.antimatter.replay.HookCheck.check(targetClassName, targetClass, mixinInfo.getClassNode(0));
        }
    }
}
