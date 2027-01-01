package ee.vance.antimatter.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What is looked at in a test and where from. Everything is built with the game's own commands in the world that was made for the
 * benchmark, always at the same places, so two runs show the same.
 */
enum Stage {
    /** The way of the earlier benchmark, there and back over grown land: 75 blocks west and back in half a minute. */
    FLIGHT(3) {
        @Override
        double[] eye(double t) {
            return new double[]{-39.5 - 75 * (1 - Math.cos(2 * Math.PI * t / 30)), 130, .5, 90, 20};
        }
    },
    /** Animals and villagers on a meadow above the land. They walk and think as they do in the game. */
    CROWD(5) {
        @Override
        double[] eye(double t) {
            return new double[]{16 + 5 * Math.sin(2 * Math.PI * t / 15), 208, 43, 180, 22};
        }

        @Override
        List<String> build() {
            var out = new ArrayList<String>();
            out.add("fill 0 199 0 31 199 31 minecraft:grass_block");
            for (String side : new String[]{"0 200 0 31 201 0", "0 200 31 31 201 31", "0 200 0 0 201 31", "31 200 0 31 201 31"}) out.add("fill " + side + " minecraft:glass");
            for (int i = 0; i < 256; i++) out.add(String.format(Locale.ROOT, "summon minecraft:%s %.1f 200 %.1f", WHO[(i * 7 + i / 16 * 3) % WHO.length], 1.8 + i % 16 * 1.87, 1.8 + i / 16 * 1.87));
            return out;
        }

        @Override
        List<String> clear() {
            return List.of("kill @e[type=!minecraft:player]", "fill 0 199 0 31 201 31 minecraft:air", "kill @e[type=minecraft:item]");
        }
    },
    /** Steps full of chests, shulker boxes, signs, bells and banners. */
    STORAGE(5) {
        @Override
        double[] eye(double t) {
            return new double[]{16 + 5 * Math.sin(2 * Math.PI * t / 15), 212, 41, 180, 8};
        }

        @Override
        List<String> build() {
            var out = new ArrayList<String>();
            for (int i = 0; i < 16; i++) {
                int z = 30 - 2 * i, y = 200 + i;
                out.add(String.format(Locale.ROOT, "fill 0 %d %d 31 %d %d minecraft:smooth_stone", y - 1, z - 1, y - 1, z));
                out.add(String.format(Locale.ROOT, "fill 0 %d %d 31 %d %d minecraft:%s", y, z, y, z, WHAT[i % WHAT.length]));
            }
            return out;
        }

        @Override
        List<String> clear() {
            return List.of("fill 0 199 -1 31 216 31 minecraft:air", "kill @e[type=minecraft:item]");
        }
    },
    /** Straight on over land nobody has been to: it is made, lit and built while one flies. */
    NEW_LAND(4) {
        @Override
        double[] eye(double t) {
            return new double[]{-39.5, 150, .5 - 35 * t, 180, 20};
        }
    };

    private static final String[] WHO = {"cow", "sheep", "pig", "chicken", "villager", "horse", "mooshroom", "iron_golem"};
    private static final String[] WHAT = {"chest[facing=south]", "red_shulker_box", "oak_sign[rotation=0]", "ender_chest[facing=south]", "white_banner[rotation=0]", "bell[facing=south]", "blue_shulker_box", "trapped_chest[facing=south]"};

    /** Seconds from the moment it is built until it is measured. */
    final int settle;

    Stage(int settle) {
        this.settle = settle;
    }

    /** x, y, z, the direction and how far down one looks, t seconds after the beginning. */
    abstract double[] eye(double t);

    List<String> build() {
        return List.of();
    }

    List<String> clear() {
        return List.of();
    }

    /** What makes the world quiet. The names of the rules differ between versions of the game: a command it does not know says so to nobody. */
    static final List<String> QUIET = List.of("time set 6000", "weather clear",
            "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false", "gamerule doTileDrops false", "gamerule doEntityDrops false", "gamerule doMobLoot false",
            "gamerule advance_time false", "gamerule advance_weather false", "gamerule spawn_mobs false", "gamerule block_drops false", "gamerule entity_drops false", "gamerule mob_drops false");
}
