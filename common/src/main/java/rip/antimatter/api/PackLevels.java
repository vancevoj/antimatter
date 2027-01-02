package rip.antimatter.api;

import java.util.List;
import java.util.Map;

/** The levels of quality of Antimatter's own shader packs, for whoever chooses them by itself (Best Graphics). The add-on answers; without it there are none. Render thread. */
public final class PackLevels {
    public interface Source {
        /** Every pack that has levels, with the one it is set to. */
        Map<String, String> chosen();

        /** From the least to the best. */
        List<String> levels(String pack);

        /** What a pack is set to when nobody has chosen. */
        String standard(String pack);

        /** Sets it. A pack that draws goes on with its old level until everything for the new one is there. */
        void choose(String pack, String level);

        /** The pack that draws now or as soon as it is ready, if it has levels, or null. */
        String drawing();

        /** Something of the pack is being made: what a frame costs says nothing now. */
        boolean changing();
    }

    /** What the player has locked there: Best Graphics leaves it as it is. The core answers. */
    public interface Locks {
        /** Best Graphics is on, so a lock has something to say. */
        boolean there();

        boolean locked(String pack);

        /** Locks the level it has now, or gives it back. */
        void lock(String pack, boolean on);
    }

    private static Locks locks;

    /** Null until the game runs. */
    public static Locks locks() {
        return locks;
    }

    public static void answer(Locks l) {
        locks = l;
    }

    private static Source source;
    private static boolean byItself;

    private PackLevels() {
    }

    public static void register(Source s) {
        source = s;
    }

    /** Null without the add-on, or with one from before it had levels. */
    public static Source source() {
        return source;
    }

    /** What changes from now on is changed by Best Graphics and not by the player: nothing needs to be said about it. */
    public static void byItself(boolean on) {
        byItself = on;
    }

    public static boolean byItself() {
        return byItself;
    }
}
