package ee.vance.antimatter.mesher;

import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.phys.Vec3;

/**
 * Water and lava: FluidRenderer.tesselate with the blocks and their light taken from the cells. The sums are done in
 * the game's order, so every height and texture place comes out the same to the last bit.
 */
final class Fluids {
    private static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
    private static final int[] OFF = Build.OFF;
    /** The order in which the game goes around a block. */
    private static final int[] AROUND = {NORTH, EAST, SOUTH, WEST};
    private static final int[] STEP_X = {0, 0, 0, 0, -1, 1}, STEP_Z = {0, 0, -1, 1, 0, 0};

    private final Build b;
    // the block being built
    private Runs runs;
    private int layer, place, color, number;
    private long mask;
    // the last still top, which on open water is also the next one
    private Runs topRuns;
    private int topKind = -1, topBack;
    private float topHeight;
    private TextureAtlasSprite topSprite;

    Fluids(Build b) {
        this.b = b;
    }

    private Info at(int cell) {
        return b.infos[b.cells[cell] & 0xFFFF];
    }

    /** FluidRenderer.isFaceOccludedByState with the side of the block in the way that faces the fluid. */
    private static boolean covered(Info by, int d, float height) {
        int o = d ^ 1;
        if ((by.openSides >> o & 1) != 0) return false;
        if ((by.fullSides >> o & 1) != 0) return d != UP || height == 1.0F;
        return FluidRenderer.isFaceOccludedByState(Part.DIRS[d], height, by.state);
    }

    /** A side of the fluid that is not next to the same fluid and that its own block (a waterlogged one) leaves open. */
    private static boolean open(Info s, Info next, int d) {
        if (next.asks) return FluidRenderer.shouldRenderFace(s.fluidState, s.state, Part.DIRS[d], next.state);
        return next.liquid != s.liquid && !covered(s, d ^ 1, 1.0F);
    }

    private float height(Fluid type, int cell) {
        Info i = at(cell);
        if (i.liquid == type) return at(cell + OFF[UP]).liquid == type ? 1.0F : i.fluidHeight;
        return i.solidMaterial ? -1.0F : 0.0F;
    }

    private float corner(Fluid type, float self, float a, float c, int cell) {
        if (c >= 1.0F || a >= 1.0F) return 1.0F;
        float sum = 0, count = 0;
        if (c > 0.0F || a > 0.0F) {
            float h = height(type, cell);
            if (h >= 1.0F) return 1.0F;
            if (h >= 0.8F) {
                sum += h * 10.0F;
                count += 10.0F;
            } else if (h >= 0.0F) {
                sum += h;
                count++;
            }
        }
        if (self >= 0.8F) {
            sum += self * 10.0F;
            count += 10.0F;
        } else if (self >= 0.0F) {
            sum += self;
            count++;
        }
        if (c >= 0.8F) {
            sum += c * 10.0F;
            count += 10.0F;
        } else if (c >= 0.0F) {
            sum += c;
            count++;
        }
        if (a >= 0.8F) {
            sum += a * 10.0F;
            count += 10.0F;
        } else if (a >= 0.0F) {
            sum += a;
            count++;
        }
        return sum / count;
    }

    /** The brighter of a cell and the one above it, block and sky apart. */
    private int light(int cell) {
        int a = b.lit(cell), c = b.lit(cell + OFF[UP]);
        return Math.max(a & 0xF0000, c & 0xF0000) >>> 12 | Math.max(a & 0xF00000, c & 0xF00000);
    }

    void render(Info s, int self, int x, int y, int z, int place, long mask) {
        Fluid type = s.liquid;
        Info down = at(self + OFF[DOWN]), up = at(self + OFF[UP]), north = at(self + OFF[NORTH]), south = at(self + OFF[SOUTH]), west = at(self + OFF[WEST]), east = at(self + OFF[EAST]);
        boolean top = up.liquid != type, bottom = open(s, down, DOWN) && !covered(down, DOWN, 0.8888889F);
        boolean n = open(s, north, NORTH), so = open(s, south, SOUTH), w = open(s, west, WEST), e = open(s, east, EAST);
        if (!(top || bottom || e || w || n || so)) return;
        Table.FluidLook look = s.look;
        if (look == null) s.look = look = b.table.fluid(s.fluidState);
        int elsewhere = b.moved(s.fluidNumber);
        layer = elsewhere >= 0 ? elsewhere : look.model().layer().ordinal();
        number = s.fluidNumber | 1 << 24;
        runs = b.runs[layer];
        this.place = place;
        this.mask = mask;
        color = look.tint() == null ? -1 : b.color(look.tint(), s.state, x, y, z);
        CardinalLighting shade = b.region.cardinalLighting();
        float own = height(type, self), ne, nw, se, sw;
        if (own >= 1.0F) {
            ne = nw = se = sw = 1.0F;
        } else {
            float hn = height(type, self + OFF[NORTH]), hs = height(type, self + OFF[SOUTH]), he = height(type, self + OFF[EAST]), hw = height(type, self + OFF[WEST]);
            ne = corner(type, own, hn, he, self + OFF[NORTH] + OFF[EAST]);
            nw = corner(type, own, hn, hw, self + OFF[NORTH] + OFF[WEST]);
            se = corner(type, own, hs, he, self + OFF[SOUTH] + OFF[EAST]);
            sw = corner(type, own, hs, hw, self + OFF[SOUTH] + OFF[WEST]);
        }
        float floor = bottom ? 0.001F : 0.0F;
        if (top && !covered(up, UP, Math.min(Math.min(nw, sw), Math.min(se, ne)))) {
            nw -= 0.001F;
            sw -= 0.001F;
            se -= 0.001F;
            ne -= 0.001F;
            top(s, self, look, nw, sw, se, ne, Math.round(shade.up() * 255.0F) & 0xFF);
        }
        if (bottom) {
            TextureAtlasSprite t = look.model().stillMaterial().sprite();
            float u0 = t.getU0(), u1 = t.getU1(), v0 = t.getV0(), v1 = t.getV1();
            face(0.0F, floor, 0.0F, UVPair.pack(u0, v0), 1.0F, floor, 0.0F, UVPair.pack(u1, v0), 1.0F, floor, 1.0F, UVPair.pack(u1, v1), 0.0F, floor, 1.0F, UVPair.pack(u0, v1),
                    Math.round(shade.down() * 255.0F) & 0xFF, light(self + OFF[DOWN]), DOWN, false);
        }
        if (!(n || so || w || e)) return;
        float fx = x, fz = z;
        int around = light(self);
        for (int d : AROUND) {
            float h0, h1, x0, x1, z0, z1;
            Info next;
            switch (d) {
                case NORTH -> {
                    if (!n) continue;
                    h0 = nw;
                    h1 = ne;
                    x0 = fx;
                    x1 = fx + 1.0F;
                    z0 = z1 = fz + 0.001F;
                    next = north;
                }
                case SOUTH -> {
                    if (!so) continue;
                    h0 = se;
                    h1 = sw;
                    x0 = fx + 1.0F;
                    x1 = fx;
                    z0 = z1 = fz + 1.0F - 0.001F;
                    next = south;
                }
                case WEST -> {
                    if (!w) continue;
                    h0 = sw;
                    h1 = nw;
                    x0 = x1 = fx + 0.001F;
                    z0 = fz + 1.0F;
                    z1 = fz;
                    next = west;
                }
                default -> {
                    if (!e) continue;
                    h0 = ne;
                    h1 = se;
                    x0 = x1 = fx + 1.0F - 0.001F;
                    z0 = fz;
                    z1 = fz + 1.0F;
                    next = east;
                }
            }
            if (covered(next, d, Math.max(h0, h1))) continue;
            TextureAtlasSprite t = look.model().flowingMaterial().sprite();
            boolean overlay = false;
            if ((next.asks ? next.state.shouldDisplayFluidOverlay(b.region, b.beside.setWithOffset(b.pos, Part.DIRS[d]), s.fluidState) : next.overlay) && look.model().overlayMaterial() != null) {
                t = look.model().overlayMaterial().sprite();
                overlay = true;
            }
            float u0 = t.getU(0.0F), u1 = t.getU(0.5F), v01 = t.getV((1.0F - h0) * 0.5F), v02 = t.getV((1.0F - h1) * 0.5F), v1 = t.getV(0.5F);
            float side = d <= SOUTH ? shade.north() : shade.west();
            int bright = Math.round(shade.up() * side * 255.0F) & 0xFF;
            float ax = x0 - fx, az = z0 - fz, cx = x1 - fx, cz = z1 - fz;
            face(ax, h0, az, UVPair.pack(u0, v01), cx, h1, cz, UVPair.pack(u1, v02), cx, floor, cz, UVPair.pack(u1, v1), ax, floor, az, UVPair.pack(u0, v1), bright, around, d, !overlay);
        }
    }

    private void top(Info s, int self, Table.FluidLook look, float nw, float sw, float se, float ne, int bright) {
        boolean back = back(s.liquid, self + OFF[UP]);
        int light = light(self);
        float u00, u01, u10, u11, v00, v01, v10, v11;
        double flowX, flowZ;
        if (still(s, self)) {
            TextureAtlasSprite t = look.model().stillMaterial().sprite();
            if (nw == sw && sw == se && se == ne && topKind >= 0 && topRuns == runs && topHeight == nw && topSprite == t && topKind < runs.kinds) {
                put(topKind, bright, light);
                if (!back) return;
                if (topBack >= 0) {
                    put(topBack, bright, light);
                    return;
                }
                float u0 = t.getU0(), u1 = t.getU1(), v0 = t.getV0(), v1 = t.getV1();
                topBack = quad(0.0F, nw, 0.0F, UVPair.pack(u0, v0), 1.0F, ne, 0.0F, UVPair.pack(u1, v0), 1.0F, se, 1.0F, UVPair.pack(u1, v1), 0.0F, sw, 1.0F, UVPair.pack(u0, v1), DOWN);
                put(topBack, bright, light);
                return;
            }
            flowX = flowZ = 0;
        } else {
            Vec3 flow = s.fluidState.getFlow(b.region, b.pos);
            flowX = flow.x;
            flowZ = flow.z;
        }
        if (flowX == 0.0 && flowZ == 0.0) {
            TextureAtlasSprite t = look.model().stillMaterial().sprite();
            u00 = t.getU0();
            v00 = t.getV0();
            u01 = u00;
            v01 = t.getV1();
            u10 = t.getU1();
            v10 = v01;
            u11 = u10;
            v11 = v00;
            if (nw == sw && sw == se && se == ne) {
                topRuns = runs;
                topHeight = nw;
                topSprite = t;
                topKind = quad(0.0F, nw, 0.0F, UVPair.pack(u00, v00), 0.0F, sw, 1.0F, UVPair.pack(u01, v01), 1.0F, se, 1.0F, UVPair.pack(u10, v10), 1.0F, ne, 0.0F, UVPair.pack(u11, v11), UP);
                topBack = -1;
                put(topKind, bright, light);
                if (back) {
                    topBack = quad(0.0F, nw, 0.0F, UVPair.pack(u00, v00), 1.0F, ne, 0.0F, UVPair.pack(u11, v11), 1.0F, se, 1.0F, UVPair.pack(u10, v10), 0.0F, sw, 1.0F, UVPair.pack(u01, v01), DOWN);
                    put(topBack, bright, light);
                }
                return;
            }
        } else {
            float angle = (float) Mth.atan2(flowZ, flowX) - (float) (Math.PI / 2);
            float sin = Mth.sin(angle) * 0.25F, cos = Mth.cos(angle) * 0.25F;
            TextureAtlasSprite t = look.model().flowingMaterial().sprite();
            u00 = t.getU(0.5F + (-cos - sin));
            v00 = t.getV(0.5F + (-cos + sin));
            u01 = t.getU(0.5F + (-cos + sin));
            v01 = t.getV(0.5F + (cos + sin));
            u10 = t.getU(0.5F + (cos + sin));
            v10 = t.getV(0.5F + (cos - sin));
            u11 = t.getU(0.5F + (cos - sin));
            v11 = t.getV(0.5F + (-cos - sin));
        }
        face(0.0F, nw, 0.0F, UVPair.pack(u00, v00), 0.0F, sw, 1.0F, UVPair.pack(u01, v01), 1.0F, se, 1.0F, UVPair.pack(u10, v10), 1.0F, ne, 0.0F, UVPair.pack(u11, v11), bright, light, UP, back);
    }

    /** FluidState.shouldRenderBackwardUpFace: something open next to the block above. */
    private boolean back(Fluid type, int above) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -Build.WIDE; dz <= Build.WIDE; dz += Build.WIDE) {
                int v = b.cells[above + dx + dz];
                if ((v & Build.SOLID) == 0 && b.infos[v & 0xFFFF].liquid != type) return true;
            }
        }
        return false;
    }

    /** The common cases in which FlowingFluid.getFlow gives nothing: every side holds as much of the same fluid, or a block that leads nowhere. */
    private boolean still(Info s, int self) {
        if (!(s.liquid instanceof FlowingFluid) || !Table.own(s.liquid.getClass()) || s.fluidState.isFalling()) return false;
        for (int d : AROUND) {
            Info i = at(self + OFF[d]);
            if (i.liquid == s.liquid) {
                if (i.fluidHeight != s.fluidHeight) return false;
            } else if (i.fluid) {
                continue; // another fluid does not count
            } else if (!i.state.is(BlockTags.BLOCKS_FLUID_FLOW) && at(self + OFF[d] + OFF[DOWN]).liquid == s.liquid) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- faces

    private int quad(float x0, float y0, float z0, long uv0, float x1, float y1, float z1, long uv1, float x2, float y2, float z2, long uv2, float x3, float y3, float z3, long uv3, int direction) {
        long r = runs.draft();
        Records.corner(r, 0, x0, y0, z0, uv0);
        Records.corner(r, 1, x1, y1, z1, uv1);
        Records.corner(r, 2, x2, y2, z2, uv2);
        Records.corner(r, 3, x3, y3, z3, uv3);
        if (b.pack) Records.pack(r);
        return runs.same(r, direction);
    }

    private void face(float x0, float y0, float z0, long uv0, float x1, float y1, float z1, long uv1, float x2, float y2, float z2, long uv2, float x3, float y3, float z3, long uv3,
                      int bright, int light, int direction, boolean back) {
        put(quad(x0, y0, z0, uv0, x1, y1, z1, uv1, x2, y2, z2, uv2, x3, y3, z3, uv3, direction), bright, light);
        if (back) put(quad(x0, y0, z0, uv0, x3, y3, z3, uv3, x2, y2, z2, uv2, x1, y1, z1, uv1, direction ^ 1), bright, light);
    }

    private void put(int kind, int bright, int light) {
        long l = Build.bytes(light) * 0x0001000100010001L;
        int side = b.sides && layer != 2 ? Records.side(runs.kind[kind]) : ee.vance.antimatter.modern.FaceOrder.FREE;
        runs.face(side, place | (color >>> 24 & 255L) << 32 | (long) color << 40, bright * 0x01010101 & 0xFFFFFFFFL | l << 32, l >>> 32 | (long) kind << 32, b.pack ? b.where(number) | (long) Math.max(1, bright) << 48 : 0L);
        runs.seen[kind] |= mask;
    }

    /** A new section: what was remembered belongs to the last one. */
    void forget() {
        topKind = topBack = -1;
        topRuns = null;
        topSprite = null;
    }
}
