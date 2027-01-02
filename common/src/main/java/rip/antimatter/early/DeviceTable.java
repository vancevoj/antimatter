package rip.antimatter.early;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The recommended vanilla video settings for a device class, set by the button Performance in Video
 * Settings; {@link #plain} is what the button Default sets, and what a first start gives. Only settings that cost frame time are part of it, plus
 * the frame rate limit (always Unlimited) and VSync (always off) on every device class; view bobbing, field of view,
 * GUI scale, menu blur, chat, accessibility, sound, controls, smooth lighting and the fullscreen resolution are never
 * changed.
 *
 * <p>This is the starting table the Benchmark refines: each row is a first estimate per device class, and a measured
 * result for the actual renderer replaces it where the Benchmark has one (render scale and shadow quality today).
 *
 * <p>This table is for frames first: a high frame rate and high lows on every class, also far
 * above what a screen shows, in trade for details one hardly misses, never for something ugly. No default goes beyond
 * render distance 12 and simulation distance 10; the land behind that is Distant Land's, at a fraction of the cost.
 *
 * <p>Sources (Benchmark reports and lab runs, 2026-12): a Meteor Lake laptop (IGPU_MID, power limited) is bound by the
 * geometry of the sections in view, and an integrated part of the class above it by the processor, with the graphics
 * unit busy for a quarter of the frame; both gain more from shorter distances than from any picture setting. Discrete
 * cards are bound by the graphics card from 1080p on.
 *
 * @param graphics       options.txt graphicsMode: {@link #FAST} or {@link #FANCY} (never Fabulous)
 * @param clouds         {@link #CLOUDS_OFF}, {@link #CLOUDS_FAST} or {@link #CLOUDS_FANCY}
 * @param particles      {@link #PARTICLES_ALL}, {@link #PARTICLES_DECREASED} or {@link #PARTICLES_MINIMAL}
 * @param entityDistance entity distance in percent (100 is the game's default)
 * @param biomeBlend     the game's biome blend radius (0 is off, 1 is 3x3, 2 is the default 5x5)
 */
public final class DeviceTable {
    private final Tier tier;
    private final int renderDistance;
    private final int simulationDistance;
    private final int graphics;
    private final int clouds;
    private final int particles;
    private final int entityDistance;
    private final int mipmapLevels;
    private final int biomeBlend;

    public DeviceTable(Tier tier, int renderDistance, int simulationDistance, int graphics, int clouds,
                          int particles, int entityDistance, int mipmapLevels, int biomeBlend) {
        renderDistance = Math.min(renderDistance, MOST_RENDER_DISTANCE);
        simulationDistance = Math.min(simulationDistance, Math.min(renderDistance, MOST_SIMULATION_DISTANCE));
        this.tier = tier;
        this.renderDistance = renderDistance;
        this.simulationDistance = simulationDistance;
        this.graphics = graphics;
        this.clouds = clouds;
        this.particles = particles;
        this.entityDistance = entityDistance;
        this.mipmapLevels = mipmapLevels;
        this.biomeBlend = biomeBlend;
    }

    public Tier tier() { return tier; }
    public int renderDistance() { return renderDistance; }
    public int simulationDistance() { return simulationDistance; }
    public int graphics() { return graphics; }
    public int clouds() { return clouds; }
    public int particles() { return particles; }
    public int entityDistance() { return entityDistance; }
    public int mipmapLevels() { return mipmapLevels; }
    public int biomeBlend() { return biomeBlend; }

    @Override public boolean equals(Object value) {
        if (value == this) return true;
        if (!(value instanceof DeviceTable)) return false;
        DeviceTable that = (DeviceTable) value;
        return java.util.Objects.equals(this.tier, that.tier)
                && this.renderDistance == that.renderDistance
                && this.simulationDistance == that.simulationDistance
                && this.graphics == that.graphics
                && this.clouds == that.clouds
                && this.particles == that.particles
                && this.entityDistance == that.entityDistance
                && this.mipmapLevels == that.mipmapLevels
                && this.biomeBlend == that.biomeBlend;
    }

    @Override public int hashCode() {
        return java.util.Objects.hash(this.tier, this.renderDistance, this.simulationDistance, this.graphics, this.clouds, this.particles, this.entityDistance, this.mipmapLevels, this.biomeBlend);
    }

    /** No default goes further, on any computer and however it is chosen. What lies beyond is Distant Land's. */
    public static final int MOST_RENDER_DISTANCE = 12, MOST_SIMULATION_DISTANCE = 10;


    /** Device classes: the render scale class of {@link HardwareDefaults} split further by memory and CPU threads. */
    public enum Tier {
        DISCRETE_HIGH("discrete graphics, high class"),
        DISCRETE("discrete graphics"),
        /** Integrated parts with discrete class throughput (Strix Halo): the discrete row. */
        IGPU_HIGH("integrated graphics, high class"),
        /** GeForce GT and MX, old GTX, entry workstation and Radeon R5, R7 and RX 550 class cards, 2 GB cards. */
        DISCRETE_LOW("discrete graphics, entry class"),
        IGPU_MID("integrated graphics, mid class"),
        IGPU_LOW("integrated graphics, low class"),
        /** Software renderers and unrecognised adapters: no vanilla setting is changed. */
        UNKNOWN("an unrecognised graphics device");

        public final String label;

        Tier(String label) {
            this.label = label;
        }
    }

    public static final int FAST = 0, FANCY = 1;
    public static final int CLOUDS_OFF = 0, CLOUDS_FAST = 1, CLOUDS_FANCY = 2;
    public static final int PARTICLES_ALL = 0, PARTICLES_DECREASED = 1, PARTICLES_MINIMAL = 2;

    // ------------------------------------------------------------------ the starting table (refined by the Benchmark)

    /** 8 GB class cards (they report a little under 8 GiB), 12 or more CPU threads, 16 GB class RAM. */
    public static final DeviceTable DISCRETE_HIGH_TABLE =
            new DeviceTable(Tier.DISCRETE_HIGH, 12, 10, FANCY, CLOUDS_FANCY, PARTICLES_ALL, 100, 4, 2);
    public static final DeviceTable DISCRETE_TABLE =
            new DeviceTable(Tier.DISCRETE, 10, 8, FANCY, CLOUDS_FANCY, PARTICLES_ALL, 100, 4, 2);
    /** Strix Halo class: 40 RDNA 3.5 compute units are in discrete territory, so the discrete row applies. */
    public static final DeviceTable IGPU_HIGH_TABLE =
            new DeviceTable(Tier.IGPU_HIGH, 10, 8, FANCY, CLOUDS_FANCY, PARTICLES_ALL, 100, 4, 2);
    /**
     * Entry class cards (GT 1030, MX 450, GTX 750, RX 550, 2 GB cards) have about the throughput of the integrated mid
     * class, so they get its distances and Fast graphics; particles stay at All because the card does not share a power
     * budget with the CPU.
     */
    public static final DeviceTable DISCRETE_LOW_TABLE =
            new DeviceTable(Tier.DISCRETE_LOW, 8, 6, FAST, CLOUDS_FAST, PARTICLES_ALL, 100, 4, 1);
    /** Measured class (Meteor Lake): geometry and power bound, so every section less lifts the 1% low; Fast graphics as measured. */
    public static final DeviceTable IGPU_MID_TABLE =
            new DeviceTable(Tier.IGPU_MID, 8, 6, FAST, CLOUDS_FAST, PARTICLES_DECREASED, 100, 4, 1);
    public static final DeviceTable IGPU_LOW_TABLE =
            new DeviceTable(Tier.IGPU_LOW, 8, 6, FAST, CLOUDS_OFF, PARTICLES_DECREASED, 75, 4, 0);

    static final long HIGH_VRAM_KB = 7L << 20;
    static final int HIGH_THREADS = 12;
    static final long HIGH_RAM = 15L << 30;
    /** The longer distance of the high row keeps more chunk data in the Java heap. */
    static final long HIGH_HEAP = 3500L << 20;
    /** Heap limits on the render distance: under 3 GiB at most 10, under 2 GiB at most 8. */
    static final long SMALL_HEAP = 3L << 30, TINY_HEAP = 2L << 30;
    /** CPUs with this many threads or fewer build chunks and run the integrated server on the same few cores. */
    static final int FEW_THREADS = 4;
    /** Up to this many threads the integrated server's simulation competes with section builds: simulation at most 8. */
    static final int SOME_THREADS = 6;
    /**
     * Machines with less RAM than this (8 GB class, which reports 7.3 to 7.8 GiB) share it between the game, the
     * operating system and, on integrated graphics, video memory: render distance at most 10, simulation at most 8.
     */
    static final long LOW_RAM = 12L << 30;
    /** The game's frame rate limit slider value meaning Unlimited. */
    public static final int UNLIMITED_FPS = 260;

    /** The device class from the adapter and the machine; {@code vramKb} -1 or {@code ram}/{@code heap} 0 or less: unknown. */
    public static Tier tier(HardwareDefaults.GpuKind kind, HardwareDefaults.GpuClass cls, long vramKb, int threads,
                            long ram, long heap) {
        return tier(kind, cls, null, vramKb, threads, ram, heap);
    }

    /** As {@link #tier(HardwareDefaults.GpuKind, HardwareDefaults.GpuClass, long, int, long, long)}, with the renderer string for entry class cards. */
    public static Tier tier(HardwareDefaults.GpuKind kind, HardwareDefaults.GpuClass cls, String renderer, long vramKb,
                            int threads, long ram, long heap) {
        switch (kind) {
            case DISCRETE:
                return HardwareDefaults.entryDiscrete(kind, renderer, vramKb) ? Tier.DISCRETE_LOW
                    : vramKb >= HIGH_VRAM_KB && threads >= HIGH_THREADS && ram >= HIGH_RAM && heap >= HIGH_HEAP
                    ? Tier.DISCRETE_HIGH : Tier.DISCRETE;
            case INTEGRATED:
                switch (cls) {
                    case IGPU_LOW: return Tier.IGPU_LOW;
                    case IGPU_MID:
                        return Tier.IGPU_MID;
                // an integrated part without a render scale class is the high class (classOf: Strix Halo);
                    case NONE: return Tier.IGPU_HIGH;
                    default: throw new AssertionError(cls);
                }
            case SOFTWARE: case UNKNOWN: return Tier.UNKNOWN;
            default: throw new AssertionError(kind);
        }
    }

    /** The row for the adapter as probed (vendor and renderer strings), with the heap, RAM and CPU limits applied. */
    public static DeviceTable of(HardwareDefaults.GpuKind kind, String vendor, String renderer, long vramKb, int threads,
                                 long ram, long heap) {
        return of(kind, HardwareDefaults.classOf(kind, vendor, renderer), renderer, vramKb, threads, ram, heap);
    }

    /**
     * What the preset Default sets on this device: Minecraft's own look. The distances stay below what its memory holds, and the simulation, which nobody sees, is the one of {@link #of}. Null for
     * {@link Tier#UNKNOWN}, as there.
     */
    public static DeviceTable plain(DeviceTable row, long ram, long heap) {
        if (row == null) return null;
        int far = MOST_RENDER_DISTANCE;
        if (heap > 0 && heap < TINY_HEAP) far = 8;
        else if (heap > 0 && heap < SMALL_HEAP || ram > 0 && ram < LOW_RAM) far = 10;
        return new DeviceTable(row.tier, far, row.simulationDistance, FANCY, CLOUDS_FANCY, PARTICLES_ALL, 100, 4, 2);
    }

    /** The row for a device, with the heap, RAM and CPU limits applied; null for {@link Tier#UNKNOWN}. */
    public static DeviceTable of(HardwareDefaults.GpuKind kind, HardwareDefaults.GpuClass cls, long vramKb, int threads,
                                 long ram, long heap) {
        return of(kind, cls, null, vramKb, threads, ram, heap);
    }

    static DeviceTable of(HardwareDefaults.GpuKind kind, HardwareDefaults.GpuClass cls, String renderer, long vramKb,
                          int threads, long ram, long heap) {
        DeviceTable row;
        switch (tier(kind, cls, renderer, vramKb, threads, ram, heap)) {
            case DISCRETE_HIGH: row = DISCRETE_HIGH_TABLE; break;
            case DISCRETE: row = DISCRETE_TABLE; break;
            case IGPU_HIGH: row = IGPU_HIGH_TABLE; break;
            case DISCRETE_LOW: row = DISCRETE_LOW_TABLE; break;
            case IGPU_MID: row = IGPU_MID_TABLE; break;
            case IGPU_LOW: row = IGPU_LOW_TABLE; break;
            case UNKNOWN: row = null; break;
            default: throw new AssertionError(tier(kind, cls, renderer, vramKb, threads, ram, heap));
        }
        if (row == null) return null;
        int rd = row.renderDistance, sim = row.simulationDistance;
        if (heap > 0 && heap < TINY_HEAP) rd = Math.min(rd, 8);
        else if (heap > 0 && heap < SMALL_HEAP) rd = Math.min(rd, 10);
        if (ram > 0 && ram < LOW_RAM) {
            rd = Math.min(rd, 10);
            sim = Math.min(sim, 8);
        }
        if (threads > 0 && threads <= FEW_THREADS) {
            rd = Math.min(rd, 8);
            sim = Math.min(sim, 6);
        } else if (threads > 0 && threads <= SOME_THREADS) {
            sim = Math.min(sim, 8);
        }
        sim = Math.min(sim, rd);
        return rd == row.renderDistance && sim == row.simulationDistance ? row
                : new DeviceTable(row.tier, rd, sim, row.graphics, row.clouds, row.particles, row.entityDistance,
                row.mipmapLevels, row.biomeBlend);
    }

    /**
     * The frame rate limit to use: always Unlimited, on every device class and whatever the display's refresh rate.
     * It is applied once at the first start and by the button, so a limit the player picks later stays.
     */
    public static int framerateLimit() {
        return UNLIMITED_FPS;
    }

    /** VSync: always off, on every device class (applied once at the first start and by the button, as the limit). */
    public static boolean vsync() {
        return false;
    }

    /** "render distance 10, simulation distance 8, graphics Fast, ..." for logs and the confirmation screen. */
    public String describe() {
        List<String> out = new ArrayList<>();
        out.add("render distance " + renderDistance);
        out.add("simulation distance " + simulationDistance);
        out.add("graphics " + (graphics == FAST ? "Fast" : "Fancy"));
        out.add("clouds " + (java.util.Objects.equals(clouds, CLOUDS_OFF) ? ("Off") : (java.util.Objects.equals(clouds, CLOUDS_FAST) ? ("Fast") : ("Fancy"))));
        out.add("particles " + (java.util.Objects.equals(particles, PARTICLES_ALL) ? ("All") : (java.util.Objects.equals(particles, PARTICLES_DECREASED) ? ("Decreased") : ("Minimal"))));
        out.add("entity distance " + entityDistance + "%");
        out.add("mipmap levels " + mipmapLevels);
        out.add("biome blend " + (biomeBlend == 0 ? "Off" : String.format(Locale.ROOT, "%dx%d", 2 * biomeBlend + 1, 2 * biomeBlend + 1)));
        return String.join(", ", out);
    }
}
