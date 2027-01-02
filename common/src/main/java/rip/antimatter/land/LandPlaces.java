package rip.antimatter.land;

import net.minecraft.world.gen.FlatGeneratorInfo;
import net.minecraft.world.gen.NoiseGeneratorPerlin;
import net.minecraft.world.gen.feature.*;
import net.minecraft.world.biome.BiomeGenBase;

import java.util.*;

/** Preview surface features in the player's own world. Each worker computes on its own scratch terrain.
 * The terrain generator stops at raw terrain. No feature places a block or requests a world chunk.
 * A population square straddles four chunks, so neighbours share the same immutable predictions. */
final class LandPlaces {
    private final LandSeed land;
    // A patch never leaves these four chunks. Keep the references on this worker
    // so hundreds of scatter attempts need at most four shared terrain lookups.
    private final long[][] patchColumns = new long[4][];
    private final LandVillages villages;
    private final long seed, stepX, stepZ;
    private final boolean decorate, water, lava, natural;
    private final NoiseGeneratorPerlin flowers = new NoiseGeneratorPerlin(new Random(2345L), 1);
    private final LandGrid<Square> plans;

    LandPlaces(LandSeed land, LandSeed.Recipe recipe, LandSeed.Empty scratch, FlatGeneratorInfo flat) {
        this.land = land;
        this.plans = recipe.plans;
        seed = recipe.seed;
        Random coordinates = new Random(seed);
        long dx = coordinates.nextLong(), dz = coordinates.nextLong();
        villages = new LandVillages(scratch, recipe, flat, dx, dz);
        stepX = dx / 2 * 2 + 1;
        stepZ = dz / 2 * 2 + 1;
        natural = flat == null;
        decorate = flat == null || flat.getWorldFeatures().containsKey("decoration");
        water = flat == null || flat.getWorldFeatures().containsKey("lake");
        lava = flat == null || flat.getWorldFeatures().containsKey("lava_lake");
    }

    private static int id(BiomeGenBase biome) {
        return biome.biomeID;
    }

    static final class Square {
        LandPool pond, magma;
        List<LandSpring> springs;
        final List<Tree> grove = new ArrayList<>();
        final Patches patches = new Patches();
    }

    private Square square(int x, int z) {
        Square known = plans.get(x, z);
        if (known != null) return known;
        Square next = new Square();
        Sequence rng = new Sequence((x * stepX + z * stepZ) ^ seed);
        int a = x << 4, b = z << 4;
        BiomeGenBase biome = land.terrain(x + 1, z + 1).biomes[0];
        int number = id(biome);
        if ((water || lava) && !villages.visit(land, a + 8, b + 8, null, null, number)) {
            if (water && number != 2 && number != 17 && rng.nextInt(4) == 0)
                next.pond = LandPool.predict(rng, land, a, b, false);
            if (lava && rng.nextInt(8) == 0)
                next.magma = LandPool.predict(rng, land, a, b, true);
        }
        if (decorate) {
            java.util.Arrays.fill(patchColumns, null);
            forest(next, a, b, rng, biome, number);
        }
        plans.put(x, z, next);
        return next;
    }

    long[] paint(int cx, int cz, LandSeed.Ground ground) {
        long[] columns = ground.columns.clone();
        boolean[] reserved = new boolean[256];
        int x = cx << 4, z = cz << 4;
        BiomeGenBase biome = ground.biomes[136];
        villages.visit(land, x, z, columns, reserved, id(biome));
        if (!water && !lava && !decorate) return columns;
        Square[] neighbours = {square(cx - 1, cz - 1), square(cx, cz - 1), square(cx - 1, cz), square(cx, cz)};
        int tint = LandWorld.water(biome);
        for (Square s : neighbours) {
            if (s.pond != null) s.pond.paint(x, z, columns, reserved, tint);
            if (s.magma != null) s.magma.paint(x, z, columns, reserved, tint);
        }
        if (natural && aboveSea(ground.columns)) {
            // An outlet can drain up to 24 blocks from its square. Inspect a fixed
            // neighbourhood so crossing a chunk border never depends on build order.
            for (int b = cz - 2; b <= cz + 1; b++) for (int a = cx - 2; a <= cx + 1; a++) {
                List<LandSpring> springs = square(a, b).springs;
                if (springs != null) for (LandSpring spring : springs)
                    columns = spring.paint(x, z, columns, reserved, tint);
            }
        }
        for (Square s : neighbours) for (Tree tree : s.grove)
            tree.paint(x, z, columns, reserved);
        for (int i = 0; i < 4; i++) neighbours[i].patches.paint(3 - i, columns, reserved);
        return columns;
    }

    private static boolean aboveSea(long[] columns) {
        for (int i = 0; i < 256; i++) if (LandColumn.top(columns[i]) >= 64) return true;
        return false;
    }

    /** Avoid fetching adjacent terrain to draw a tree smaller than a single far-horizon sample. */
    long distant(LandSeed.Ground tile, int i, int x, int z, int level) {
        long c = tile.columns[i];
        if (!decorate || LandColumn.kind(c) != LandColumn.GROUND || !LandColumn.grassy(c) || LandColumn.floating(c)) return c;
        BiomeGenBase biome = tile.biomes[i];
        int biomeId = id(biome), count = count(biomeId);
        if (count < 1) return c;
        int kind = species(biomeId);
        double share = Math.min(.93, count * .063);
        double height = kind == LandTree.JUNGLE ? 12 : kind == LandTree.SPRUCE ? 8 : 6;
        LandLook.Biome learned = land.looks == null ? null : land.looks.of(Integer.toString(biomeId));
        if (learned != null && learned.trees() > .025) {
            share = learned.trees();
            height = Math.max(3, learned.height());
        }
        int top = LandColumn.top(c);
        long forest = LandTree.column(level, x + ((int)seed & 65535), z + ((int)(seed >>> 16) & 65535), top,
                (a, b) -> top, share, height, kind, LandWorld.foliage(biome, x, z, kind));
        return forest == 0 ? c : forest;
    }

    private static int species(int id) {
        switch (id & 127) {
            case 5: case 19: case 30: case 31: case 32: case 33: return LandTree.SPRUCE;
            case 21: case 22: case 23: return LandTree.JUNGLE;
            case 27: case 28: return LandTree.BIRCH;
            case 29: return LandTree.DARK;
            case 35: case 36: return LandTree.ACACIA;
            default: return LandTree.OAK;
        }
    }

    // The vanilla biome ids are stable on this client. A negative count disables the extra tree roll.
    private static int count(int id) {
        if (id == 132) return 6;
        if (id == 163 || id == 164) return 2;
        switch (id & 127) {
            case 4: case 5: case 18: case 19: case 27: case 28: case 30: case 31: case 32: case 33: return 10;
            case 3: case 20: return 0;
            case 34: return id >= 128 ? 0 : 3;
            case 6: case 23: return 2;
            case 21: case 22: return 50;
            case 29: return 16;
            case 35: case 36: return 1;
            case 38: return 5;
            case 1: return -1;
            case 12: case 13: return 0;
            default: return -1;
        }
    }

    /** Java's ordinary world decoration sequence, private to one square. Skip a group
     * of attempts in logarithmic time instead of rolling thousands of unused ore positions. */
    private static final class Sequence extends Random {
        private static final long serialVersionUID = 1L;
        private static final long FACTOR = 0x5deece66dL, MASK = (1L << 48) - 1;
        private long state;

        Sequence(long seed) { super(seed); }

        @Override public void setSeed(long seed) {
            super.setSeed(seed);
            state = (seed ^ FACTOR) & MASK;
        }

        @Override protected int next(int bits) {
            state = (state * FACTOR + 11) & MASK;
            return (int)(state >>> (48 - bits));
        }

        void skip(int draws) {
            long scale = FACTOR, offset = 11;
            for (; draws > 0; draws >>>= 1) {
                if ((draws & 1) != 0) state = (state * scale + offset) & MASK;
                offset = (scale + 1) * offset & MASK;
                scale = scale * scale & MASK;
            }
        }
    }

    private void forest(Square square, int x, int z, Sequence rng, BiomeGenBase biome, int biomeId) {
        int count = count(biomeId);
        if ((count < 0 && (biomeId & 127) != 1) || biome.getClass().getPackage() != BiomeGenBase.class.getPackage()) return;
        int type = biomeId & 127;
        // Eight dungeon attempts usually consume five draws apiece. Successful dungeons,
        // underground features and rejected trees can change later positions in a real chunk.
        rng.skip(40);
        boolean tulips = type == 1 && meadow(x + 8, z + 8);
        if (type == 1) {
            if (!tulips) pair(square, x, z, rng, LandPlants.TALL, 7);
            if (biomeId == 129) pair(square, x, z, rng, LandPlants.SUNFLOWER, 10);
        }
        if (type == 29) {
            for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) {
                int tx = x + 9 + 4 * a + rng.nextInt(3), tz = z + 9 + 4 * b + rng.nextInt(3);
                if (rng.nextInt(20) != 0) tree(square, tx, tz, rng, biome, biomeId);
            }
            return;
        }
        // Tall plants are attempted before the ordinary decorator in these biomes.
        if (type == 5 || type == 19 || type == 30 || type == 31 || type == 35 || type == 36)
            pair(square, x, z, rng, type >= 35 ? LandPlants.TALL : LandPlants.BRACKEN, 7);
        if (type == 4 || type == 18 || type == 27 || type == 28) {
            int flowers = rng.nextInt(5) - 3 + (biomeId == 132 ? 2 : 0);
            for (int i = 0; i < flowers; i++) {
                int pick = rng.nextInt(3);
                int plant = pick == 0 ? LandPlants.LILAC : pick == 1 ? LandPlants.ROSE : LandPlants.PEONY;
                int before = square.patches.size;
                for (int attempt = 0; attempt < 5 && square.patches.size == before; attempt++)
                    pair(square, x, z, rng, plant, 1);
            }
        }
        // Account for the regular ore attempts by their random draw counts only:
        // position, angle, two endpoints, then a double per step, plus the extra lapis height draw.
        rng.skip(100 * 6 + 2201 * 2 + 1);
        int patches = type == 6 ? 1 : 5;
        for (int j = 0; j < patches; j++) {
            int a = x + 8 + rng.nextInt(16), b = z + 8 + rng.nextInt(16);
            if (LandColumn.kind(land.surface(a, b)) == LandColumn.WATER) rng.nextInt();
        }
        if (rng.nextInt(10) == 0) count++;
        for (int i = 0; i < count; i++) {
            int a = x + 8 + rng.nextInt(16), b = z + 8 + rng.nextInt(16);
            tree(square, a, b, rng, biome, biomeId);
        }
        if (natural) plantsAndSprings(square, x, z, rng, biomeId, tulips);
    }

    // Flower forests use a colour field. Picking at random here would shift
    // every subsequent cluster and all the grass that follows.
    private int forestFlower(int x, int z) {
        double hue = (1.0 + flowers.func_151601_a(x / 48.0, z / 48.0)) * .5;
        int index = Math.max(0, Math.min(9, (int) (hue * 10)));
        if (index == 0) return LandPlants.YELLOW;
        int sprite = LandPlants.POPPY + index - 1;
        return sprite == LandPlants.ORCHID ? LandPlants.POPPY : sprite;
    }

    private boolean meadow(int x, int z) {
        return flowers.func_151601_a(x / 200.0, z / 200.0) < -.8;
    }

    /** Decoration attempts are contained in a square of four chunks. Store only
     * plausible plant positions, then check the final ground after lakes and trees. */
    private static final class Patches {
        private int[] entries;
        private int size;

        void add(int x, int y, int z, int plant) {
            if (entries == null) entries = new int[24];
            if (size == entries.length) entries = java.util.Arrays.copyOf(entries, size * 2);
            int quadrant = (x >> 4) | (z >> 4) << 1;
            entries[size++] = x & 15 | (z & 15) << 4 | quadrant << 8 | y << 10 | plant << 18;
        }

        void paint(int quadrant, long[] columns, boolean[] reserved) {
            for (int i = 0; i < size; i++) {
                int entry = entries[i], cell = entry & 255;
                if ((entry >> 8 & 3) != quadrant || reserved[cell]) continue;
                long c = columns[cell];
                if (LandColumn.top(c) == (entry >> 10 & 255) && LandColumn.bed(c) == 0)
                    columns[cell] = LandPlants.set(c, entry >> 18);
            }
        }
    }

    private void pair(Square square, int x, int z, Sequence rng, int plant, int count) {
        if (!natural) { rng.skip(count * (3 + 64 * 6)); return; }
        for (int j = 0; j < count; j++) {
            int a = 8 + rng.nextInt(16), b = 8 + rng.nextInt(16);
            int h = Math.max(1, LandColumn.top(land.surface(x + a, z + b)));
            scatter(square, x, z, rng, a, b, h, rng.nextInt(h + 32), plant, 64);
        }
    }

    private void scatter(Square square, int x, int z, Sequence rng, int a, int b,
                         int height, int y, int sprite, int count) {
        if (Math.abs(y - height) > 12) {
            rng.skip(count * 6);
            return;
        }
        for (int i = 0; i < count; i++) {
            int px = a + rng.nextInt(8) - rng.nextInt(8);
            int py = y + rng.nextInt(4) - rng.nextInt(4);
            int pz = b + rng.nextInt(8) - rng.nextInt(8);
            if (py < 1 || py > 255) continue;
            int quadrant = (px >> 4) | (pz >> 4) << 1;
            long[] data = patchColumns[quadrant];
            if (data == null) {
                data = land.terrain((x + px) >> 4, (z + pz) >> 4).columns;
                patchColumns[quadrant] = data;
            }
            long c = data[(pz & 15) << 4 | (px & 15)];
            if (LandColumn.top(c) == py && LandColumn.grassy(c)) square.patches.add(px, py, pz, sprite);
        }
    }

    // The seed describes a prediction. The first actual chunk replaces all of it.
    private void plantsAndSprings(Square square, int x, int z, Sequence rng, int biomeId, boolean tulips) {
        int type = biomeId & 127, grass = 1, plants = 2;
        boolean springs = true;
        switch (type) {
            case 1:
                grass = tulips ? 5 : 10;
                plants = tulips ? 15 : 4;
                break;
            case 4: case 18: case 27: case 28:
                grass = biomeId == 132 ? 1 : 2;
                if (biomeId == 132) plants = 100;
                break;
            case 3: case 20: case 34: break;
            case 35: case 36: grass = 20; plants = 4; springs = false; break;
            case 5: case 19: case 30: case 31: grass = 1; springs = false; break;
            case 32: case 33: grass = 7; springs = false; break;
            case 6: grass = 5; plants = 1; springs = false; break;
            case 21: case 22: case 23: grass = 25; plants = 4; springs = false; break;
            default: return;
        }
        for (int i = 0; i < plants; i++) {
            int a = 8 + rng.nextInt(16), b = 8 + rng.nextInt(16);
            int h = Math.max(1, LandColumn.top(land.surface(x + a, z + b)));
            int y = rng.nextInt(h + 32), plant;
            if (type == 1) {
                if (meadow(x + a, z + b)) plant = LandPlants.TULIP + (rng.nextInt(4) ^ 1);
                else if (rng.nextInt(3) == 0) plant = LandPlants.YELLOW;
                else {
                    int pick = rng.nextInt(3);
                    plant = pick == 0 ? LandPlants.POPPY : pick == 1 ? LandPlants.BLUET : LandPlants.DAISY;
                }
            } else if (type == 6) plant = LandPlants.ORCHID;
            else if (biomeId == 132) plant = forestFlower(x + a, z + b);
            else plant = rng.nextInt(3) == 0 ? LandPlants.POPPY : LandPlants.YELLOW;
            scatter(square, x, z, rng, a, b, h, y, plant, 64);
        }
        for (int i = 0; i < grass; i++) {
            int a = 8 + rng.nextInt(16), b = 8 + rng.nextInt(16);
            int h = Math.max(1, LandColumn.top(land.surface(x + a, z + b)));
            int y = Math.min(h - 1, rng.nextInt(h * 2));
            boolean taiga = type == 5 || type == 19 || type >= 30 && type <= 33;
            int plant = taiga && rng.nextInt(5) != 0 ? LandPlants.FERN : LandPlants.GRASS;
            scatter(square, x, z, rng, a, b, h, y, plant, 128);
        }
        if (!springs) return;
        if (rng.nextInt(4) == 0) rng.skip(3 + 64 * 6);
        if (rng.nextInt(8) == 0) rng.skip(3 + 64 * 6);
        rng.skip(10 * (3 + 20 * 4));
        if (rng.nextInt(32) == 0) rng.skip(3 + 64 * 6);
        for (int i = 0; i < 70; i++) {
            boolean hot = i >= 50;
            int px = x + 8 + rng.nextInt(16);
            int pz = z + 8 + rng.nextInt(16);
            int height = hot ? rng.nextInt(8 + rng.nextInt(8 + rng.nextInt(240))) : rng.nextInt(8 + rng.nextInt(248));
            LandSpring flow = LandSpring.find(land, px, height, pz, hot);
            if (flow != null) {
                if (square.springs == null) square.springs = new ArrayList<>();
                square.springs.add(flow);
            }
        }
    }

    private void tree(Square square, int x, int z, Sequence rng, BiomeGenBase biome, int biomeId) {
        // Ask the vanilla biome which species it would choose. Never run or mutate its generator.
        WorldGenAbstractTree choice = biome.genBigTreeChance(rng);
        long ground = land.surface(x, z);
        int base = LandColumn.top(ground), kind = species(biomeId);
        int radius = 2, height, depth = 4, corners = 0;
        boolean plain = false;
        if (choice instanceof WorldGenTaiga1) {
            kind = LandTree.SPRUCE;
            height = 8 + rng.nextInt(5);
            depth = 4 + rng.nextInt(2);
            radius = 1 + rng.nextInt(depth);
        } else if (choice instanceof WorldGenTaiga2) {
            kind = LandTree.SPRUCE;
            height = 7 + rng.nextInt(4);
            depth = height - 1 - rng.nextInt(2);
            radius = 2 + rng.nextInt(2);
        } else if (choice instanceof WorldGenCanopyTree) {
            kind = LandTree.DARK;
            height = 7 + rng.nextInt(3) + rng.nextInt(2);
            radius = 3;
        } else if (choice instanceof WorldGenSavannaTree) {
            kind = LandTree.ACACIA;
            height = 6 + rng.nextInt(3) + rng.nextInt(3);
            depth = 2;
            radius = 3;
        } else if (choice instanceof WorldGenMegaPineTree) {
            kind = LandTree.SPRUCE;
            height = 14 + rng.nextInt(15);
            depth = height / 2;
            radius = 3;
        } else if (choice instanceof WorldGenHugeTrees) {
            kind = LandTree.JUNGLE;
            height = 15 + rng.nextInt(16);
            radius = 4;
            depth = 6;
        } else if (choice instanceof WorldGenShrub) {
            height = 3;
            depth = 3;
            kind = LandTree.JUNGLE;
        } else if (choice instanceof WorldGenBigTree) {
            height = 5 + new Random(rng.nextLong()).nextInt(12);
            depth = Math.max(4, height / 2);
            radius = height > 9 ? 3 : 2;
        } else if (choice instanceof WorldGenSwamp) {
            height = 6 + rng.nextInt(4);
            radius = 3;
        } else {
            boolean birch = choice instanceof WorldGenForest;
            kind = birch ? LandTree.BIRCH : kind == LandTree.JUNGLE ? kind : LandTree.OAK;
            height = (birch ? 6 : 5) + rng.nextInt(3);
            if (birch && biomeId >= 128 && (biomeId & 127) == 27) height += rng.nextInt(7);
            plain = true;
        }
        if (LandColumn.kind(ground) != LandColumn.GROUND || LandColumn.floating(ground) || base + height > 256) return;
        if (!LandColumn.grassy(ground) && kind != LandTree.SPRUCE && kind != LandTree.JUNGLE && kind != LandTree.ACACIA) return;
        // A later attempt starts above the previous crown. There is no soil there.
        for (Tree other : square.grove) if (other.covers(x, z, base)) return;
        if (plain) {
            for (int i = 0; i < 16; i++) if (rng.nextBoolean()) corners |= 1 << i;
        } else if (choice instanceof WorldGenTaiga2) rng.skip(2);
        else if (choice instanceof WorldGenCanopyTree) rng.skip(20);
        else if (choice instanceof WorldGenSavannaTree) rng.skip(6);
        int tint = LandWorld.foliage(biome, x, z, kind);
        square.grove.add(new Tree(x, z, base + height, radius, depth, kind, tint, corners));
    }

    private static final class Tree {
        final int x, z, top, radius, depth, kind, tint, corners;
        Tree(int x, int z, int top, int radius, int depth, int kind, int tint, int corners) {
            this.x = x;
            this.z = z;
            this.top = top;
            this.radius = radius;
            this.depth = depth;
            this.kind = kind;
            this.tint = tint;
            this.corners = corners;
        }

        boolean covers(int a, int b, int ground) {
            int dx = Math.abs(x - a), dz = Math.abs(z - b);
            if (dx > radius || dz > radius || top <= ground) return false;
            if (kind == LandTree.SPRUCE) return dx != radius || dz != radius;
            if (radius == 2 && depth == 4) {
                if (dx < 2 || dz < 2) return true;
                int corner = (a > x ? 2 : 0) + (b > z ? 1 : 0);
                return (corners & 0x11 << corner) != 0;
            }
            return dx * dx + dz * dz <= radius * radius + 1;
        }

        void paint(int x0, int z0, long[] columns, boolean[] reserved) {
            int x1 = Math.min(x0 + 15, x + radius), z1 = Math.min(z0 + 15, z + radius);
            for (int b = Math.max(z0, z - radius); b <= z1; b++) for (int a = Math.max(x0, x - radius); a <= x1; a++) {
                int i = (b - z0) * 16 + a - x0;
                long old = columns[i];
                if (reserved[i] || LandColumn.kind(old) == LandColumn.VOID || LandColumn.floating(old)) continue;
                int dx = Math.abs(x - a), dz = Math.abs(z - b), reach = Math.max(dx, dz);
                int ground = LandColumn.kind(old) == LandColumn.TREE ? LandColumn.ground(old) : LandColumn.top(old);
                int roof = top;
                if (kind == LandTree.SPRUCE) {
                    if (dx == radius && dz == radius) continue;
                    roof -= reach * (depth > 6 ? 2 : 1);
                } else if (radius == 2 && depth == 4) {
                    if (reach == 2) roof -= 2;
                    if (reach > 0 && dx == dz) {
                        int corner = (a > x ? 2 : 0) + (b > z ? 1 : 0);
                        if (reach == 1) {
                            roof -= (corners & 1 << (corner + 8)) == 0 ? 2 : 1;
                        } else if ((corners & 1 << (corner + 4)) == 0) {
                            if ((corners & 1 << corner) == 0) continue;
                            roof--;
                        }
                    }
                } else {
                    if (dx * dx + dz * dz > radius * radius + 1) continue;
                    if (reach == radius) roof--;
                }
                if (roof <= LandColumn.top(old) || roof - ground > LandColumn.MOST_GAP) continue;
                int gap = Math.max(0, Math.min(roof - 1, top - depth) - ground);
                columns[i] = LandColumn.tree(roof, ground, gap, tint, 0, kind, reach == 0 || LandColumn.trunk(old));
            }
        }
    }
}
