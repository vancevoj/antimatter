package ee.vance.antimatter.terrain;

import java.util.Locale;

/**
 * The arithmetic of terrain.farTerrain, free of game classes so it can be tested: where the far distance lies, which
 * sections are far (with a band of one chunk so a section near the line does not flip), and the rule switches.
 */
final class FarZone {
    /** Half the width of the band around the far distance, in chunks. */
    static final double BAND = 0.5;

    private FarZone() {
    }

    /**
     * The far distance in chunks for a render distance: {@code from} when set (above 0), otherwise two thirds of the
     * render distance rounded, at least 6. 0 when it is not below the render distance (nothing would be far).
     */
    static int from(int renderDistance) {
        int d = Math.max(6, Math.round(renderDistance * 2f / 3f));
        return d < renderDistance ? d : 0;
    }

    /** Horizontal distance in chunks from the camera to the centre of a section column. */
    static double distance(double camX, double camZ, int sx, int sz) {
        double dx = (sx << 4) + 8 - camX;
        double dz = (sz << 4) + 8 - camZ;
        return Math.sqrt(dx * dx + dz * dz) / 16.0;
    }

    /**
     * Whether a section is built far. A far section stays far until it comes inside {@code from - BAND}; a full one
     * stays full until it goes beyond {@code from + BAND}; a section built for the first time is far beyond
     * {@code from}.
     */
    static boolean far(int previous, double distance, double from) {
        if (from <= 0) {
            return false;
        }
        return switch (previous) {
            case 1 -> distance > from - BAND;
            case 0 -> distance > from + BAND;
            default -> distance >= from;
        };
    }

    /** The {@code previous} argument of {@link #far}: 1 last built far, 0 last built full, -1 never built here. */
    static int previous(boolean builtFar, boolean builtFull) {
        return builtFar ? 1 : builtFull ? 0 : -1;
    }

    /** What the render thread does with a built section: 1 rebuild full (inward), 2 rebuild far (outward), 0 nothing. */
    static int swap(boolean builtFar, double distance, double from) {
        if (builtFar) {
            return from <= 0 || distance <= from - BAND ? 1 : 0;
        }
        return from > 0 && distance > from + BAND ? 2 : 0;
    }

    /** Rule mask from a comma list of plants, caves, merge (all, or none for an empty list). */
    static int rules(String list) {
        if (list == null) {
            return FarTerrain.PLANTS | FarTerrain.CAVES | FarTerrain.MERGE;
        }
        int mask = 0;
        for (String part : list.toLowerCase(Locale.ROOT).split("[,+ ]")) {
            switch (part.trim()) {
                case "plants" -> mask |= FarTerrain.PLANTS;
                case "caves" -> mask |= FarTerrain.CAVES;
                case "merge" -> mask |= FarTerrain.MERGE;
                case "all" -> mask |= FarTerrain.PLANTS | FarTerrain.CAVES | FarTerrain.MERGE;
                default -> {
                    // unknown words are ignored
                }
            }
        }
        return mask;
    }
}
