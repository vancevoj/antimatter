package rip.antimatter.core;

import rip.antimatter.early.Old;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Other mods that do Antimatter's work. The game starts with them, and Antimatter's own part for the same job steps back or
 * runs next to theirs: slower than alone, and with nobody having tried every pair. So every start says which ones are there
 * (client/RivalsNotice) and what they cost.
 *
 * <p>FerriteCore and ModernFix are not among them. A pack with hundreds of mods needs less memory with them than with Antimatter alone, and whoever took them out for Antimatter ran into the limit
 * of the memory: ATM10 then kept a tenth more, and with 6 GB there was a frame every half second.
 */
public final class Rivals {
    /** The job both do. The word is the end of the key antimatter.rivals.JOB. */
    public enum Job {
        LAND, SHADERS, SCREEN, MOBS, HIDDEN, LOADING, TICKS, LIGHT, WORLDGEN, PARTICLES, BLOCKS;

        public String key() {
            return "antimatter.rivals." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final class Rival {
        private final String id;
        private final String name;
        private final Job job;

        public Rival(String id, String name, Job job) {
            this.id = id;
            this.name = name;
            this.job = job;
        }

        public String id() { return id; }
        public String name() { return name; }
        public Job job() { return job; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Rival)) return false;
            Rival that = (Rival) value;
            return java.util.Objects.equals(this.id, that.id)
                    && java.util.Objects.equals(this.name, that.name)
                    && java.util.Objects.equals(this.job, that.job);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.id, this.name, this.job);
        }

    }

    /** In the order in which they are listed: what costs most comes first. Add-ons of Sodium are not here, they come with it. */
    private static final Map<String, Rival> KNOWN = new LinkedHashMap<>();
    private static List<Rival> found = Old.list();

    private static void add(Job job, String... idsAndNames) {
        for (int i = 0; i < idsAndNames.length; i += 2) KNOWN.put(idsAndNames[i], new Rival(idsAndNames[i], idsAndNames[i + 1], job));
    }

    static {
        add(Job.LAND, "nothirium", "Nothirium", "vintagium", "Vintagium", "celeritas", "Celeritas", "optifine", "OptiFine");
        add(Job.LAND, "sodium", "Sodium", "embeddium", "Embeddium", "rubidium", "Rubidium", "magnesium", "Magnesium", "vulkanmod", "VulkanMod", "canvas", "Canvas", "nvidium", "Nvidium");
        add(Job.SHADERS, "iris", "Iris", "oculus", "Oculus");
        add(Job.HIDDEN, "entityculling", "EntityCulling", "moreculling", "More Culling");
        add(Job.MOBS, "acceleratedrendering", "Accelerated Rendering");
        add(Job.SCREEN, "immediatelyfast", "ImmediatelyFast", "exordium", "Exordium");
        add(Job.TICKS, "lithium", "Lithium", "radium", "Radium", "canary", "Canary", "badoptimizations", "BadOptimizations", "fastsuite", "FastSuite");
        add(Job.LOADING, "smoothboot", "Smooth Boot", "lazydfu", "LazyDFU");
        add(Job.LIGHT, "scalablelux", "ScalableLux", "starlight", "Starlight", "phosphor", "Phosphor");
        add(Job.WORLDGEN, "c2me", "C2ME", "noisium", "Noisium", "noisiumed", "Noisiumed", "moonrise", "Moonrise", "vmp", "Very Many Players");
        add(Job.BLOCKS, "enhancedblockentities", "Enhanced Block Entities");
        add(Job.PARTICLES, "asyncparticles", "AsyncParticles");
    }

    private Rivals() {
    }

    /** Once at every start, with every installed mod id (null: unknown). */
    public static void look(Collection<String> modIds) {
        found = in(modIds);
        for (Rival r : found) Log.warn(r.name() + " does the same work as Antimatter. It slows Antimatter down and the game may break. Remove " + r.name() + " for full speed.");
    }

    static List<Rival> in(Collection<String> modIds) {
        if (modIds == null) return Old.list();
        List<Rival> out = new ArrayList<>();
        for (Rival r : KNOWN.values()) if (modIds.contains(r.id())) out.add(r);
        return Old.copyList(out);
    }

    public static List<Rival> found() {
        return found;
    }
}
