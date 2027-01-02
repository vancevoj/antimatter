package rip.antimatter.land;

import java.util.*;
import net.minecraft.world.gen.FlatGeneratorInfo;
import net.minecraft.world.gen.structure.*;

/** Read only the layout of a vanilla village. The game chooses its pieces in memory,
 * before any terrain is touched. Draw their footprints ourselves on the preview. */
final class LandVillages {
    private final LandSeed.Empty scratch;
    private final long seed, stepX, stepZ;
    private final int spacing, size;
    private static final Lot[] NONE = new Lot[0];
    private final Map<Long, Lot[]> cells = new LinkedHashMap<Long, Lot[]>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Lot[]> entry) { return size() > 256; }
    };

    private static int option(Map<?, ?> options, String name, int standard, int min, int max) {
        if (options == null || options.get(name) == null) return standard;
        try { return Math.min(max, Math.max(min, Integer.parseInt(options.get(name).toString()))); }
        catch (NumberFormatException ignore) { return standard; }
    }

    LandVillages(LandSeed.Empty scratch, LandSeed.Recipe recipe, FlatGeneratorInfo flat, long stepX, long stepZ) {
        this.scratch = scratch;
        this.seed = recipe.seed;
        this.stepX = stepX;
        this.stepZ = stepZ;
        Map<?, ?> options = flat == null ? null : (Map<?, ?>)flat.getWorldFeatures().get("village");
        size = option(options, "size", flat == null ? 0 : 1, 0, 8);
        spacing = recipe.structures && (flat == null || options != null)
                ? option(options, "distance", 32, 9, 65536) : 0;
    }

    private Lot[] village(int x, int z) {
        long key = (long)x << 32 | z & 0xffffffffL;
        Lot[] lots = cells.get(key);
        if (lots == null) {
            lots = layout(x, z);
            cells.put(key, lots);
        }
        return lots;
    }

    private Lot[] layout(int regionX, int regionZ) {
        // One candidate per region. The biome check uses the coarse generation layer.
        Random r = new Random(seed + 10387312L + regionX * 341873128712L + regionZ * 132897987541L);
        int x = regionX * spacing + r.nextInt(spacing - 8);
        int z = regionZ * spacing + r.nextInt(spacing - 8);
        if (!scratch.getWorldChunkManager().areBiomesViable(16 * x + 8, 16 * z + 8, 0, MapGenVillage.villageSpawnBiomes))
            return NONE;
        r.setSeed(seed ^ stepX * x ^ stepZ * z);
        r.nextInt();
        MapGenVillage.Start plan = new MapGenVillage.Start(scratch, r, x, z, size);
        if (!plan.isSizeableStructure()) return NONE;
        List<Lot> lots = new ArrayList<>();
        for (Object piece : plan.getComponents()) {
            if (!(piece instanceof StructureComponent)) continue;
            StructureComponent part = (StructureComponent)piece;
            int kind = part instanceof StructureVillagePieces.Road ? ROAD
                    : part instanceof StructureVillagePieces.Field1 || part instanceof StructureVillagePieces.Field2 ? FIELD
                    : part instanceof StructureVillagePieces.Well ? WELL
                    : part instanceof StructureVillagePieces.Church ? CHURCH
                    : part instanceof StructureVillagePieces.Torch ? LAMP
                    : part instanceof StructureVillagePieces.House2 ? SMITH : HOUSE;
            lots.add(new Lot(part.getBoundingBox(), kind));
        }
        return lots.toArray(new Lot[lots.size()]);
    }

    private static final int ROAD = 1, FIELD = 2, HOUSE = 3, CHURCH = 4, WELL = 5, LAMP = 6, SMITH = 7;

    private static final class Lot {
        final int x0, z0, x1, z1, kind, height;
        int floor = Integer.MIN_VALUE;
        Lot(StructureBoundingBox box, int kind) {
            x0 = box.minX;
            z0 = box.minZ;
            x1 = box.maxX;
            z1 = box.maxZ;
            this.kind = kind;
            height = Math.max(3, Math.min(14, box.getYSize()));
        }

        boolean meets(int x, int z) {
            return x0 <= x + 15 && z0 <= z + 15 && x1 >= x && z1 >= z;
        }

        void paint(LandSeed land, int x, int z, long[] columns, boolean[] reserved, boolean desert, boolean pine) {
            if (floor == Integer.MIN_VALUE && kind != ROAD) {
                // A common floor for every part of a building, even when it crosses a tile edge.
                int levels = 0, count = 0;
                for (int a = x0; a <= x1; a += 2) for (int b = z0; b <= z1; b += 2) {
                    long c = land.surface(a, b);
                    if (LandColumn.kind(c) == LandColumn.VOID) continue;
                    levels += LandColumn.top(c);
                    count++;
                }
                floor = count == 0 ? 0 : levels / count;
            }
            int boards = desert ? 0xd8cb91 : pine ? 0x735437 : 0xae8956;
            for (int b = Math.max(z, z0); b <= Math.min(z + 15, z1); b++)
                for (int a = Math.max(x, x0); a <= Math.min(x + 15, x1); a++) {
                    int i = (b - z) * 16 + a - x;
                    long old = columns[i];
                    if (LandColumn.kind(old) == LandColumn.VOID || LandColumn.floating(old)) continue;
                    int ground = LandColumn.top(old), y = floor, rgb = boards, light = 0;
                    int ex = Math.min(a - x0, x1 - a), ez = Math.min(b - z0, z1 - b);
                    switch (kind) {
                        case ROAD:
                            y = ground;
                            rgb = LandColumn.kind(old) == LandColumn.WATER ? boards : desert ? 0xcdbf86 : 0x858483;
                            break;
                        case FIELD:
                            y++;
                            rgb = ex == 0 || ez == 0 ? 0x745132 : ((x1 - x0 > z1 - z0 ? ex : ez) % 3 == 0) ? 0x385d99 : 0x91a541;
                            break;
                        case WELL:
                            y += ex == 0 || ez == 0 ? 1 : 5;
                            rgb = desert ? boards : 0x828282;
                            break;
                        case LAMP:
                            if (a != x0 || b != z0) continue;
                            y = ground + 4;
                            light = 14;
                            break;
                        case CHURCH:
                        case SMITH:
                            y += kind == CHURCH ? height - 1 : 5;
                            rgb = desert ? boards : 0x858483;
                            break;
                        default:
                            int ridge = x1 - x0 > z1 - z0 ? ez : ex;
                            y += Math.min(height, 4 + Math.min(3, ridge));
                    }
                    if (kind != ROAD && Math.abs(y - ground) > 18) continue;
                    reserved[i] = true;
                    columns[i] = LandColumn.of(LandColumn.GROUND, Math.max(ground, y), Math.max(ground, y), rgb, light, false);
                }
        }
    }

    /** A null destination asks whether the population square intersects a village. */
    boolean visit(LandSeed land, int x, int z, long[] columns, boolean[] reserved, int biome) {
        if (spacing == 0) return false;
        int blocks = spacing * 16;
        int x0 = Math.floorDiv(x - 128, blocks), z0 = Math.floorDiv(z - 128, blocks);
        int x1 = Math.floorDiv(x + 143, blocks), z1 = Math.floorDiv(z + 143, blocks);
        boolean touched = false;
        for (int b = z0; b <= z1; b++) for (int a = x0; a <= x1; a++) {
            Lot[] lots = village(a, b);
            for (Lot lot : lots) {
                if (!lot.meets(x, z)) continue;
                if (columns == null) return true;
                lot.paint(land, x, z, columns, reserved, biome == 2 || biome == 17, biome == 5 || biome == 19);
                touched = true;
            }
        }
        return touched;
    }
}
