package ee.vance.antimatter.capes;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CapeMotionTest {
    private static final int LINKS = CapeMotion.LINKS, LAST = LINKS - 1;

    /** A cape on a player who moves by the game's rules, drawn as the game draws it. */
    private static final class Wearer {
        final CapeAnatomy player = new CapeAnatomy();
        final CapeMotion cape = new CapeMotion();
        final CapeBody body = new CapeBody();
        final CapeMesh mesh = new CapeMesh();

        void draw(int tick, float partial, int rows) {
            player.feed(cape, tick, partial);
            player.pose(body, cape, partial);
            boolean chest = (player.wears & CapeBody.CHEST) != 0;
            mesh.shape(rows, cape, body, player.sneaks ? 0.5F : 0, chest ? -0.85F : 0, chest ? 3.1F : 2, 0, 0, 0);
        }

        /** The middle of the lower end: sideways, down, out of the back. */
        float[] end() {
            float[] out = new float[3];
            for (int c = 0; c < 4; c++) for (int i = 0; i < 3; i++) out[i] += mesh.corner[mesh.rows * 12 + c * 3 + i] / 4;
            return out;
        }

        double lift(int link) {
            return Math.toDegrees(cape.bend[link]);
        }
    }

    private static double far(float[] a, float[] b) {
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2));
    }

    @Test void theSameAtEveryFrameRate() {
        int[] rates = {20, 30, 60, 144, 240, 1000};
        float[][][] seen = new float[rates.length][140][];
        for (int r = 0; r < rates.length; r++) {
            Wearer w = new Wearer();
            Random random = new Random(3);
            int tick = -1;
            for (int frame = 0; ; frame++) {
                double now = frame * 20.0 / rates[r];
                int t = (int) now;
                if (t >= 140) break;
                boolean first = t != tick;
                while (tick < t) {
                    tick++;
                    w.player.wild(random);
                    w.player.tick();
                }
                w.draw(t, (float) (now - t), 16);
                if (first && now == t) seen[r][t] = w.mesh.corner.clone();
            }
        }
        int compared = 0;
        for (int t = 0; t < 140; t++) for (int r = 1; r < rates.length; r++) {
            if (seen[0][t] == null || seen[r][t] == null) continue;
            assertArrayEquals(seen[0][t], seen[r][t], 1e-3F, "tick " + t + " at " + rates[r] + " frames");
            compared++;
        }
        assertTrue(compared > 250, "compared " + compared);
    }

    /** Cloth, not rubber: every row keeps its width, neighbouring rows their distance along both edges and across, whatever happens. */
    @Test void neverStretchesAndNeverSlidesInItsThreads() {
        Wearer w = new Wearer();
        Random r = new Random(12);
        for (int t = 0; t < 6000; t++) {
            w.player.wild(r);
            w.player.tick();
            for (int rows : new int[]{CapeMesh.NEAR, CapeMesh.MIDDLE, CapeMesh.FAR}) {
                w.draw(t, r.nextFloat(), rows);
                // the furthest capes are four straight pieces: a piece that is turned is a little shorter across
                double high = 16.0 / rows, slant = Math.hypot(10, high), give = rows == CapeMesh.FAR ? 0.03 : 0.02;
                for (int j = 0; j <= rows; j++) {
                    float[][] a = edge(w.mesh, j);
                    assertEquals(10, far(a[0], a[1]), 0.05, "the width of row " + j);
                    if (j == rows) break;
                    float[][] b = edge(w.mesh, j + 1);
                    for (int side = 0; side < 2; side++) {
                        assertEquals(high, far(a[side], b[side]), high * 0.02, "along the edge at row " + j);
                        assertEquals(slant, far(a[side], b[1 - side]), slant * give, "across at row " + j);
                    }
                }
            }
        }
    }

    /** Both ends of a row, in the middle of the thickness. */
    private static float[][] edge(CapeMesh m, int row) {
        float[][] out = new float[2][3];
        for (int side = 0; side < 2; side++) for (int i = 0; i < 3; i++) out[side][i] = (m.corner[row * 12 + side * 3 + i] + m.corner[row * 12 + side * 3 + 6 + i]) / 2;
        return out;
    }

    /** No part of the cloth can meet another: seen along one direction no row covers one above it, and no fold is sharper than the cloth is thick. */
    @Test void neverThroughItself() {
        Wearer w = new Wearer();
        Random r = new Random(21);
        for (int t = 0; t < 6000; t++) {
            w.player.wild(r);
            w.player.tick();
            w.draw(t, r.nextFloat(), 16);
            float[] f = w.mesh.facing;
            for (int j = 0; j < 16; j++) {
                int k = j * 6;
                float[][] a = edge(w.mesh, j), b = edge(w.mesh, j + 1);
                double down = 0, across = 0;
                // straight between hanging and lying level
                for (int side = 0; side < 2; side++) down += (b[side][1] - a[side][1]) * 0.77 + (b[side][2] - a[side][2]) * 0.64;
                across = (a[1][1] - a[0][1]) * 0.77 + (a[1][2] - a[0][2]) * 0.64;
                double sideways = (b[0][0] + b[1][0] - a[0][0] - a[1][0]) / 2, wide = a[1][0] - a[0][0];
                assertTrue(wide > 0 && down > 0 && wide * down / 2 - across * sideways > 0, "row " + j + " at tick " + t);
                assertTrue(f[k] * f[k + 6] + f[k + 1] * f[k + 7] + f[k + 2] * f[k + 8] > 0.9, "folded at row " + j);
                for (int face = 0; face < 2; face++) for (int side = 0; side < 2; side++) { // outside and inside stay in order
                    double d = 0;
                    for (int i = 0; i < 3; i++) d += (w.mesh.corner[(j + 1) * 12 + (face * 2 + side) * 3 + i] - w.mesh.corner[j * 12 + (face * 2 + side) * 3 + i]) * (b[side][i] - a[side][i]);
                    assertTrue(d > 0.5, "row " + j + " crosses the next one");
                }
            }
        }
    }

    /** Never in the back, the arms, the legs or through the head, on any drawn picture: with the outer layer of the skin and with every armour, walking, striking, holding, ducking, sitting, turning. */
    @Test void neverInsideThePlayer() {
        for (int rows : new int[]{CapeMesh.NEAR, CapeMesh.MIDDLE, CapeMesh.FAR}) {
            Wearer w = new Wearer();
            Random r = new Random(5);
            int sits = 0;
            for (int t = 0; t < 4000; t++) {
                w.player.wild(r);
                w.player.water = false; // swimming: inTheWater
                sits = w.player.sits ? sits + 1 : 0;
                w.player.tick();
                for (int k = 0; k < 2; k++) {
                    float partial = (k + r.nextFloat()) / 2;
                    w.draw(t, partial, rows);
                    w.player.deepest = 0;
                    w.player.where = null;
                    w.player.check(w.mesh, "tick " + t + " with " + rows + " rows, wears " + w.player.wears);
                    // further away than twelve blocks a third of a pixel is one of the screen's
                    // under the hat, where the cape begins, it may touch
                    boolean hat = w.player.where != null && w.player.where.contains("in the head");
                    assertTrue(w.player.deepest <= (rows == CapeMesh.FAR ? 0.35 : hat ? 0.2 : 0.1), w.player.where);
                    // the seat is 13.65 pixels down
                    if (sits > 20) for (int c = 0; c < w.mesh.corner.length && c < (rows + 1) * 12; c += 3) assertTrue(w.mesh.corner[c + 1] < (rows == CapeMesh.FAR ? 14 : 13.8F), "through the seat: " + w.mesh.corner[c + 1] + " in armour " + w.player.wears);
                }
            }
        }
    }

    /** While somebody swims the arms go round. Only in the half second in which the game swings them over they may come through an edge. */
    @Test void inTheWater() {
        Wearer w = new Wearer();
        w.player.water = true;
        w.player.fore = 1;
        for (int t = 0; t < 300; t++) {
            w.player.turnBy = t % 60 < 5 ? 12 : 0;
            w.player.tick();
            for (float partial = 0; partial < 1; partial += 0.25F) {
                w.draw(t, partial, 16);
                w.player.deepest = 0;
                w.player.check(w.mesh, "tick " + t + " swimming");
                if (w.player.swim == 1) assertTrue(w.player.deepest <= 0.2, w.player.where);
            }
        }
    }

    /** A quick turn: the shoulders go first and the hem last, it goes past the middle once and hardly, and lies still soon after. It does not fly level. */
    @Test void aTurnGoesThroughItAndDiesAway() {
        for (int way = -1; way <= 1; way += 2) for (int quick = 10; quick <= 40; quick += 10) {
            Wearer w = new Wearer();
            float most = 0, back = 0, aside = 0, over = 0;
            int upper = 0, lower = 0, calm = 0;
            float topMost = 0;
            float[] last = null;
            for (int t = 0; t < 60; t++) {
                w.player.turnBy = t >= 10 && t < 14 ? way * quick : 0;
                w.player.tick();
                for (int k = 0; k < 4; k++) {
                    int at = t * 4 + k;
                    w.draw(t, k / 4F, 16);
                    float end = -way * w.cape.twist[LAST], top = -way * w.cape.twist[0], out = -way * -w.end()[0];
                    if (end > most + 0.002F) {
                        most = end;
                        lower = at;
                    }
                    if (top > topMost + 0.002F) {
                        topMost = top;
                        upper = at;
                    }
                    if (t >= 14) {
                        back = Math.max(back, -end);
                        over = Math.max(over, -out);
                    }
                    aside = Math.max(aside, Math.abs(w.end()[0]));
                    assertTrue(w.lift(LAST) < 65, "the hem flies: " + w.lift(LAST));
                    if (last != null && far(last, w.end()) > 0.1) calm = at;
                    last = w.end();
                }
            }
            String turn = quick * 4 + " degrees: ";
            assertTrue(Math.toDegrees(most) > (quick == 10 ? 10 : 25) && most > topMost * 2, turn + "the hem is turned by " + Math.toDegrees(most) + ", the shoulders by " + Math.toDegrees(topMost));
            assertTrue(lower >= upper, turn + "the hem comes last");
            assertTrue(back < most * 0.17, turn + "swings back by " + back / most);
            assertTrue(calm - 56 <= 0.7 * 80, turn + "still after " + (calm - 56) / 80.0 + " seconds");
        }
    }

    /** Running lifts it, stopping lays it down from the shoulders to the hem without a hop; a jump opens it, and it sinks back without a hop too. */
    @Test void sinksAndDoesNotHop() {
        for (boolean jump : new boolean[]{false, true}) {
            Wearer w = new Wearer();
            double most = 0, lowest = 99;
            for (int t = 0; t < 130; t++) {
                w.player.fore = !jump && t < 60 ? 1 : 0;
                w.player.sprints = true;
                w.player.jumps = jump && t == 60;
                w.player.tick();
                for (int k = 0; k < 4; k++) {
                    w.draw(t, k / 4F, 16);
                    double lift = Math.toDegrees(Math.atan2(w.end()[2], w.end()[1]));
                    if (t < 74) most = Math.max(most, lift);
                    else {
                        assertTrue(lift < lowest + (lowest > 17 ? 0.2 : 1.5), // at rest it breathes by half a degree
                                 (jump ? "jump" : "stop") + " at tick " + t + ": hops from " + lowest + " to " + lift);
                        lowest = Math.min(lowest, lift);
                    }
                }
            }
            assertTrue(most > 25 && most < 66, "lifted to " + most);
            assertTrue(lowest < 17, "hangs again: " + lowest);
            for (int i = 0; i < LINKS; i++) assertEquals(5.5, w.lift(i), 2, "hangs at rest");
        }
    }

    /** Nothing trembles, not where it lies on something either: running in armour, striking, ducking and turning, looking up. And who stands still has a cape that is still. */
    @Test void neverTrembles() {
        for (int way = 0; way < 8; way++) {
            Wearer w = new Wearer();
            CapeAnatomy p = w.player;
            p.wears = way < 2 ? 15 : 0;
            p.strikes = way == 0 || way == 3 || way == 4;
            p.sneaks = way == 2;
            p.headPitch = way == 5 ? -0.6F : 0;
            float[][] seen = new float[3][];
            for (int t = 0; t < 200; t++) {
                p.fore = way < 2 || way == 5 || way == 6 ? 1 : 0;
                p.sprints = true;
                p.turnBy = (way == 2 || way == 3) && t % 40 < 4 ? t / 40 % 2 == 0 ? 30 : -30 : 0;
                p.tick();
                for (int k = 0; k < 8; k++) {
                    w.draw(t, k / 8F, 16);
                    float[] now = w.mesh.corner.clone();
                    if (t > 40) for (int i = 0; i < now.length; i++) {
                        float a = seen[1][i] - seen[0][i], b = seen[2][i] - seen[1][i], c = now[i] - seen[2][i];
                        assertFalse(a * b < 0 && b * c < 0 && Math.min(Math.abs(a), Math.min(Math.abs(b), Math.abs(c))) > 0.05F, "trembles in case " + way + " at tick " + t);
                        assertTrue(Math.abs(c - b) < 0.5F, "jumps by " + (c - b) + " in case " + way + " at tick " + t);
                        if (way == 7) assertTrue(Math.abs(c) < 0.02F, "stands and moves by " + c);
                    }
                    seen[0] = seen[1];
                    seen[1] = seen[2];
                    seen[2] = now;
                }
            }
        }
    }

    @Test void aTeleportAndALongAbsenceStartAtRest() {
        for (boolean away : new boolean[]{false, true}) {
            Wearer w = new Wearer();
            for (int t = 0; t < 45; t++) {
                w.player.fore = 1;
                w.player.tick();
                w.draw(t, 0.9F, 16);
            }
            assertTrue(w.lift(3) > 25);
            w.cape.tick(away ? 45 + 60 : 45, away ? 0 : 50, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false, false);
            w.cape.sample(0.01F);
            for (int i = 0; i < LINKS; i++) assertTrue(w.lift(i) < 9, "at rest: " + w.lift(i));
        }
    }

    @Test void nothingMakesItExplode() {
        Random r = new Random(7);
        CapeMotion cape = new CapeMotion();
        CapeBody body = new CapeBody();
        CapeMesh mesh = new CapeMesh();
        int tick = 0;
        for (int n = 0; n < 200_000; n++) {
            if (r.nextInt(3) == 0) tick += r.nextInt(12) == 0 ? r.nextInt(100) : 1;
            if (r.nextInt(5000) == 0) tick -= 50;
            if (r.nextInt(500) == 0) cape.flat();
            float wild = r.nextInt(10) == 0 ? 6 : 0.5F;
            int wears = r.nextInt(16);
            boolean seat = r.nextInt(4) == 0;
            cape.tick(tick, (r.nextFloat() - 0.5F) * wild, (r.nextFloat() - 0.5F) * wild, (r.nextFloat() - 0.5F) * wild, r.nextFloat() * 720 - 360, r.nextFloat() * 720 - 360,
                    r.nextBoolean() ? 0.5F : 0, -r.nextFloat() * 3, wears, r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextBoolean(), seat, r.nextBoolean());
            cape.sample(r.nextFloat() * 1.2F - 0.1F);
            for (int i = 0; i < LINKS; i++) assertTrue(Math.abs(cape.bend[i]) < 1.8F && Math.abs(cape.twist[i]) < 1, "link at " + cape.bend[i] + ", turned " + cape.twist[i]);
            body.body(r.nextFloat() * 4, r.nextFloat() - 0.5F, r.nextFloat() - 0.5F, wears, seat, cape.pushed);
            for (int i = 0; i < 2; i++) {
                body.arm(r.nextFloat() * 6, r.nextFloat() * 7 - 3.5F, r.nextFloat() * 7 - 3.5F, r.nextFloat() * 7 - 3.5F);
                body.leg(12, r.nextFloat() * 4, r.nextFloat() * 3 - 1.5F, r.nextFloat() - 0.5F, r.nextFloat() - 0.5F);
            }
            body.head(r.nextFloat() * 4, r.nextFloat() * 3 - 1.5F, r.nextFloat() * 2 - 1);
            mesh.shape(16, cape, body, 0, 0, 2, 0, 0, 0);
            for (float c : mesh.corner) assertTrue(Math.abs(c) < 30, "corner at " + c);
        }
    }

    /** With nothing of its own in it the mesh is the game's box, corner for corner. */
    @Test void theGamesBox() {
        Wearer w = new Wearer();
        for (int t = 0; t < 34; t++) {
            w.player.fore = 1;
            w.player.turnBy = t > 28 ? 25 : 0;
            w.player.tick();
            w.draw(t, 0.5F, 16);
        }
        assertTrue(Math.abs(w.cape.twist[LAST]) > 0.2, "it is turned");
        float lift = 0.7F, sway = 0.15F;
        w.mesh.shape(16, w.cape, w.body, 0, 0, 2, 1, lift, sway);
        var game = new Matrix4f().translate(0, 0, 2).rotateX(lift).rotateZ(sway).rotateY((float) Math.PI - sway);
        for (int j = 0; j <= 16; j++) for (int c = 0; c < 4; c++) {
            Vector3f v = game.transformPosition(new Vector3f((c & 1) == 0 ? 5 : -5, j, c < 2 ? -1 : 0));
            int k = (j * 4 + c) * 3;
            assertEquals(v.x, w.mesh.corner[k], 1e-3F);
            assertEquals(v.y, w.mesh.corner[k + 1], 1e-3F);
            assertEquals(v.z, w.mesh.corner[k + 2], 1e-3F);
        }
    }

    /** Notes everything a corner carries, as text, rounded far below what can be seen. */
    private static com.mojang.blaze3d.vertex.VertexConsumer notes(java.util.List<String> all) {
        var type = com.mojang.blaze3d.vertex.VertexConsumer.class;
        return (com.mojang.blaze3d.vertex.VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, call, a) -> {
            if (!call.getName().equals("addVertex") || a.length != 11) throw new AssertionError(call);
            for (int i : new int[]{0, 1, 2, 8, 9, 10}) a[i] = (float) a[i] + 0.001F; // no zero with a sign
            all.add(String.format(java.util.Locale.ROOT, "%.2f %.2f %.2f %d | %.3f %.3f %d %d | %.2f %.2f %.2f", a));
            return null;
        });
    }

    private static void turn(com.mojang.blaze3d.vertex.PoseStack stack, org.joml.Quaternionf by) {
        stack.last().pose().rotate(by);
        stack.last().normal().rotate(by);
    }

    /** Unbent and in one row it is corner for corner what the game writes: places, picture, directions and the order that says which side is seen. */
    @Test void writesWhatTheGameWrites() {
        float lift = 0.4F, sway = -0.1F;
        var stack = new com.mojang.blaze3d.vertex.PoseStack();
        stack.translate(3, 5, -2);
        turn(stack, new org.joml.Quaternionf().rotateY(1.1F));
        stack.scale(-1, -1, 1);
        CapeWriter writer = new CapeWriter();
        writer.mesh.shape(1, new CapeMotion(), null, 0, 0, 2, 1, lift, sway);
        java.util.List<String> ours = new java.util.ArrayList<>(), game = new java.util.ArrayList<>();
        writer.write(stack.last().pose(), stack.last().normal(), notes(ours), 7, 9, 0xFF102030);
        stack.translate(0, 0, 0.125F);
        turn(stack, new org.joml.Quaternionf().rotateX(lift).rotateZ(sway).rotateY((float) Math.PI - sway));
        new net.minecraft.client.model.geom.ModelPart.Cube(0, 0, -5, 0, -1, 10, 16, 1, 0, 0, 0, false, 64, 32, java.util.EnumSet.allOf(net.minecraft.core.Direction.class))
                .compile(stack.last(), notes(game), 7, 9, 0xFF102030);
        assertEquals(24, ours.size());
        java.util.Set<java.util.List<String>> a = new java.util.HashSet<>(), b = new java.util.HashSet<>();
        for (int i = 0; i < 24; i += 4) {
            a.add(java.util.List.copyOf(ours.subList(i, i + 4)));
            b.add(java.util.List.copyOf(game.subList(i, i + 4)));
        }
        assertEquals(b, a);
        for (int rows : new int[]{CapeMesh.NEAR, CapeMesh.MIDDLE, CapeMesh.FAR}) {
            ours.clear();
            writer.mesh.shape(rows, new CapeMotion(), null, 0, 0, 2, 0, 0, 0);
            writer.write(stack.last().pose(), stack.last().normal(), notes(ours), 7, 9, -1);
            assertEquals(rows * 16 + 8, ours.size());
        }
    }

    @Test void theLastBlocksGoOverWithoutAJump() {
        assertEquals(0, CapeMesh.game(20 * 20));
        assertEquals(1, CapeMesh.game(CapeMesh.END * CapeMesh.END - 1e-3), 1e-3);
        for (double d = 0; d < 32; d += 0.1) assertTrue(CapeMesh.game((d + 0.1) * (d + 0.1)) - CapeMesh.game(d * d) < 0.03);
    }

    @Test void onlyTheWeakestComputersStartWithoutIt() {
        var old = ee.vance.antimatter.early.HardwareDefaults.GpuKind.INTEGRATED;
        assertFalse(ee.vance.antimatter.early.HardwareDefaults.capeFits(old, "Mesa Intel(R) UHD Graphics 600 (GLK 2)", 4));
        assertFalse(ee.vance.antimatter.early.HardwareDefaults.capeFits(ee.vance.antimatter.early.HardwareDefaults.GpuKind.SOFTWARE, "llvmpipe", 24));
        assertTrue(ee.vance.antimatter.early.HardwareDefaults.capeFits(old, "Intel(R) UHD Graphics 620", 8));
        assertTrue(ee.vance.antimatter.early.HardwareDefaults.capeFits(old, "Intel(R) Iris(R) Xe Graphics", 4));
        assertTrue(ee.vance.antimatter.early.HardwareDefaults.capeFits(ee.vance.antimatter.early.HardwareDefaults.GpuKind.DISCRETE, "NVIDIA GeForce GTX 750", 4));
        assertTrue(ee.vance.antimatter.early.HardwareDefaults.capeFits(ee.vance.antimatter.early.HardwareDefaults.GpuKind.UNKNOWN, null, 2));
    }
}
