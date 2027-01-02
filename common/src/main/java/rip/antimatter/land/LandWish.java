package rip.antimatter.land;

import rip.antimatter.early.Old;

import rip.antimatter.core.Config;

import java.util.List;

/** What the player chose for distant land: how far, how fine, how fast it is made. "auto" leaves it to {@link LandPace}. */
public final class LandWish {
    public static final String DISTANCE = "land.distance", DETAIL = "land.detail", SPEED = "land.speed";
    /** In chunks; 0: automatic. */
    public static final List<Integer> DISTANCES = Old.list(0, 32, 48, 64, 96, 128, 192, 256, 384, 512, 768, 1024);
    public static final List<String> DETAILS = Old.list("auto", "low", "medium", "high", "ultra"), SPEEDS = Old.list("auto", "gentle", "fast");

    private LandWish() {
    }

    static void tell(LandPace pace) {
        pace.wish(rip.antimatter.early.GameOptions.integer(DISTANCE, 0, 0, 1024) * 16, pixels(Config.text(DETAIL, "auto")), Math.max(0, SPEEDS.indexOf(Config.text(SPEED, "auto"))));
    }

    /** How wide a column just behind the real chunks may be on the screen. Ultra shows single blocks for more than half of 2048 blocks on a screen of 900 lines, and farther on a larger one. */
    static double pixels(String detail) {
        switch (detail) {
            case "low": return 8;
            case "medium": return 5;
            case "high": return 3;
            case "ultra": return 1.3;
            default: return 0;
        }
    }

    /** From this width of a column on, in pixels, a card that finds its detail by itself shows the pictures of the ground too: it has time to spare. */
    private static final double SPARE = 3;

    /** Whether the ground close behind the real chunks shows the pictures of its blocks and its sides their layers, and not only colours. Leaves and bark always do. */
    static boolean pictures(String detail, boolean integrated, double pixels) {
        switch (detail) {
            case "high": case "ultra": return true;
            case "low": case "medium": return false;
            default: return !integrated && pixels <= SPARE;
        }
    }

    /** Where the fog begins, as a share of the way to the end of the land. {@code usual}: as it comes. Without any, a narrow rim still hides the edge. */
    public static float fogStart(float usual, int percent) {
        return percent <= 100 ? .93F + (usual - .93F) * percent / 100 : usual * (1 - .95F * (percent - 100) / 100);
    }

    /** Where nothing else is to be seen any more. */
    public static float fogEnd(int percent) {
        return percent <= 100 ? 1 : 1 - .5F * (percent - 100) / 100;
    }

    /** The distance now, in chunks. */
    public static int now() {
        return Land.range() / 16;
    }

    /** A place in the list that comes closest to so many chunks. */
    public static int index(int chunks) {
        int best = 0;
        for (int i = 1; i < DISTANCES.size(); i++) if (chunks > 0 && (best == 0 || Math.abs(DISTANCES.get(i) - chunks) < Math.abs(DISTANCES.get(best) - chunks))) best = i;
        return best;
    }
}
