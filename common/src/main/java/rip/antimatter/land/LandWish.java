package rip.antimatter.land;

import rip.antimatter.core.Config;

import java.util.List;

/** What the player chose for distant land: how far, how fine, how fast it is made. "auto" leaves it to {@link LandPace}. */
public final class LandWish {
    public static final String DISTANCE = "land.distance", DETAIL = "land.detail", SPEED = "land.speed", FOG = "land.fog";
    /** In chunks; 0: automatic. */
    public static final List<Integer> DISTANCES = List.of(0, 32, 48, 64, 96, 128, 192, 256, 384, 512, 768, 1024);
    public static final List<String> DETAILS = List.of("auto", "low", "medium", "high", "ultra"), SPEEDS = List.of("auto", "gentle", "fast");

    public static final List<Integer> FOGS = List.of(0, 25, 50, 75, 100, 125, 150, 175, 200);

    private LandWish() {
    }

    /** Where the fog begins, as a share of the way to the end of the land. {@code usual}: as it comes. Without any, a narrow rim still hides the edge. */
    static float fogStart(float usual, int percent) {
        return percent <= 100 ? .93f + (usual - .93f) * percent / 100 : usual * (1 - .95f * (percent - 100) / 100);
    }

    /** Where nothing else is to be seen any more. */
    static float fogEnd(int percent) {
        return percent <= 100 ? .96f : .96f - .5f * (percent - 100) / 100;
    }

    /** How much farther the haze of the air reaches: it has no end that could be hidden. */
    static float clearer(int percent) {
        return percent <= 100 ? 100f / Math.max(percent, 2) : 1 / (1 + (percent - 100) / 50f);
    }

    /** A place in the list that comes closest. */
    public static int fog(int percent) {
        int best = 0;
        for (int i = 1; i < FOGS.size(); i++) if (Math.abs(FOGS.get(i) - percent) < Math.abs(FOGS.get(best) - percent)) best = i;
        return best;
    }

    static void tell(LandPace pace) {
        pace.wish(Config.landDistance * 16, pixels(Config.landDetail), Math.max(0, SPEEDS.indexOf(Config.landSpeed)));
    }

    /** How wide a column just behind the real chunks may be on the screen. Ultra shows single blocks for more than half of 2048 blocks on a screen of 900 lines, and farther on a larger one. */
    static double pixels(String detail) {
        return switch (detail) {
            case "low" -> 8;
            case "medium" -> 5;
            case "high" -> 3;
            case "ultra" -> 1.3;
            default -> 0;
        };
    }

    /** From this width of a column on, in pixels, a card that finds its detail by itself shows the pictures of the ground too: it has time to spare. */
    private static final double SPARE = 3;

    /** Whether the ground close behind the real chunks shows the pictures of its blocks and its sides their layers, and not only colours. Leaves and bark always do. */
    static boolean pictures(String detail, boolean integrated, double pixels) {
        return switch (detail) {
            case "high", "ultra" -> true;
            case "low", "medium" -> false;
            default -> !integrated && pixels <= SPARE;
        };
    }

    /** The detail that comes closest to what the land has now. */
    public static String detail() {
        double now = Land.pixels();
        String best = "medium";
        for (String d : DETAILS) if (pixels(d) > 0 && Math.abs(Math.log(pixels(d) / now)) < Math.abs(Math.log(pixels(best) / now))) best = d;
        return best;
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
