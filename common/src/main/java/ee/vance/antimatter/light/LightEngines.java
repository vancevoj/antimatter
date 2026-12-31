package ee.vance.antimatter.light;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.lightengine.EngineAccess;
import net.minecraft.world.level.lighting.BlockLightEngine;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.lighting.SkyLightEngine;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Switches and step-aside for the new light engine (light.engine.*). Each part steps aside for the session when the
 * mixin plugin finds another mod's code merged into a method that part takes over (from the class bytes at transform
 * time); that engine then runs vanilla's code with the other mod's changes. Separately, when another mod changes how a
 * chunk answers getBlockState, the engine asks the chunk for every block instead of reading section palettes.
 */
public final class LightEngines {
    /** Another mod changes a method the block engine takes over. */
    static volatile String foreignBlock;
    /** Another mod changes a method the sky engine takes over. */
    static volatile String foreignSky;
    /** Another mod changes how the level's light engine runs or takes changes (the client worker steps aside). */
    static volatile String foreignClient;
    /** Another mod changes LevelChunk or ProtoChunk getBlockState. */
    static volatile String foreignStates;

    /** Methods shared by every engine part (their run, queues, state, opacity and shape helpers, storage). */
    private static final Map<String, Set<String>> SHARED = Map.of(
            "net.minecraft.world.level.lighting.LightEngine", Set.of("runLightUpdates", "propagateIncreases", "propagateDecreases",
                    "getState", "getOpacity", "shapeOccludes", "getOcclusionShape", "getChunk", "enqueueIncrease", "enqueueDecrease"),
            "net.minecraft.world.level.lighting.LayerLightSectionStorage", Set.of("getStoredLevel", "setStoredLevel",
                    "storingLightForSection", "getDataLayer", "lightOnInSection"),
            "net.minecraft.world.level.lighting.DataLayerStorageMap", Set.of("getLayer", "copyDataLayer"));
    private static final Map<String, Set<String>> BLOCK = Map.of(
            "net.minecraft.world.level.lighting.BlockLightEngine", Set.of("checkNode", "propagateIncrease", "propagateDecrease", "getEmission"));
    private static final Map<String, Set<String>> SKY = Map.of(
            "net.minecraft.world.level.lighting.SkyLightEngine", Set.of("checkNode", "propagateIncrease", "propagateDecrease",
                    "getLowestSourceY", "getChunkSources", "updateSourcesInColumn", "removeSourcesBelow", "addSourcesAbove",
                    "countEmptySectionsBelowIfAtBorder", "propagateFromEmptySections", "crossedSectionEdge", "isSourceLevel",
                    "propagateLightSources"),
            "net.minecraft.world.level.lighting.SkyLightSectionStorage", Set.of("hasLightDataAtOrBelow", "isAboveData",
                    "getTopSectionY", "getBottomSectionY"));
    private static final Map<String, Set<String>> CLIENT = Map.of(
            "net.minecraft.world.level.lighting.LevelLightEngine", Set.of("runLightUpdates", "hasLightWork", "checkBlock",
                    "updateSectionStatus", "setLightEnabled", "queueSectionData", "retainData", "propagateLightSources"),
            "net.minecraft.client.multiplayer.ClientChunkCache", Set.of("onLightUpdate"));
    private static final Map<String, Set<String>> STATES = Map.of(
            "net.minecraft.world.level.chunk.LevelChunk", Set.of("getBlockState"),
            "net.minecraft.world.level.chunk.ProtoChunk", Set.of("getBlockState"));

    private LightEngines() {
    }

    public static boolean blockActive() {
        return foreignBlock == null && Feature.LIGHT_ENGINE_BLOCK.on();
    }

    public static boolean skyActive() {
        return foreignSky == null && Feature.LIGHT_ENGINE_SKY.on();
    }

    static boolean remeshActive() {
        return Feature.LIGHT_ENGINE_REMESH.on();
    }

    public static boolean clientActive() {
        return foreignClient == null && Feature.LIGHT_ENGINE_CLIENT.on();
    }

    static boolean directStates() {
        return foreignStates == null;
    }

    /** The run for an engine the new engine covers, or null (vanilla's code for the session). */
    public static LightRun create(LightEngine<?, ?> engine) {
        if (engine instanceof BlockLightEngine) {
            return new BlockLightRun((EngineAccess) engine);
        }
        if (engine instanceof SkyLightEngine) {
            return new SkyLightRun((EngineAccess) engine);
        }
        return null;
    }

    /** Lithium's shorter way to a block of a chunk (its option world.inline_block_access): the same answers from the same palettes, only fewer calls. */
    private static final String SAME_ANSWERS = "net.caffeinemc.mods.lithium.mixin.world.inline_block_access.";

    /** From the mixin plugin's postApply for the light engine groups. */
    public static void check(String targetClassName, ClassNode target) {
        String found = foreign(SHARED, targetClassName, target);
        if (found != null) {
            stepAside("block", found);
            stepAside("sky", found);
            foreignBlock = found;
            foreignSky = found;
        }
        found = foreign(SKY, targetClassName, target);
        if (found != null) {
            stepAside("sky", found);
            foreignSky = found;
        }
        found = foreign(BLOCK, targetClassName, target);
        if (found != null) {
            stepAside("block", found);
            foreignBlock = found;
        }
        found = foreign(CLIENT, targetClassName, target);
        if (found != null) {
            stepAside("client", found);
            foreignClient = found;
        }
        found = foreign(STATES, targetClassName, target);
        if (found != null && !found.startsWith(SAME_ANSWERS)) {
            foreignStates = found;
            Log.info("Light: another mod changes " + targetClassName + ".getBlockState (" + found + "); the light engine asks the chunk for every block");
        }
    }

    private static void stepAside(String part, String found) {
        Log.info("Light: another mod changes the " + part + " light engine (" + found + "); light.engine." + part + " steps aside");
    }

    /** The first foreign mixin merged into (or called from) one of the listed methods of this class, or null. */
    static String foreign(Map<String, Set<String>> taken, String targetClassName, ClassNode target) {
        Set<String> methods = taken.get(targetClassName);
        if (methods == null) {
            return null;
        }
        List<String> foreign = new ArrayList<>();
        for (MethodNode m : target.methods) {
            if (!methods.contains(m.name)) {
                continue;
            }
            for (List<AnnotationNode> list : List.of(nonNull(m.visibleAnnotations), nonNull(m.invisibleAnnotations))) {
                for (AnnotationNode a : list) {
                    if (a.desc.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;") && a.values != null) {
                        for (int i = 0; i + 1 < a.values.size(); i += 2) {
                            if ("mixin".equals(a.values.get(i)) && !String.valueOf(a.values.get(i + 1)).startsWith("ee.vance.antimatter.")) {
                                foreign.add(String.valueOf(a.values.get(i + 1)));
                            }
                        }
                    }
                }
            }
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(target.name) && call.name.indexOf('$') > 0
                        && !call.name.startsWith("lambda$") && !call.name.contains("antimatter")) {
                    foreign.add(call.name);
                }
            }
        }
        return foreign.isEmpty() ? null : foreign.get(0);
    }

    private static List<AnnotationNode> nonNull(List<AnnotationNode> l) {
        return l == null ? List.of() : l;
    }

    /** A run failed: the part is off for the session (Guard), vanilla finishes the run. */
    static void fail(Feature f, Throwable t) {
        Guard.fail(f, t);
    }
}
