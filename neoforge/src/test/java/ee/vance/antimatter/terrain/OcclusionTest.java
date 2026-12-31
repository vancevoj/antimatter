package ee.vance.antimatter.terrain;

import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** CPU side of the indirect renderer. Every array installed into the static renderer belongs to this fixture. */
class OcclusionTest {
    private final HashMap<Field, Object> saved = new HashMap<>();
    private final ArrayList<Long> nativeArrays = new ArrayList<>();

    private <T> T set(String name, T value) throws ReflectiveOperationException {
        Field f = Occlusion.class.getDeclaredField(name);
        f.setAccessible(true);
        if (!saved.containsKey(f)) saved.put(f, f.get(null));
        f.set(null, value);
        return value;
    }

    private long allocate(int bytes) {
        long address = MemoryUtil.nmemCalloc(1, bytes);
        nativeArrays.add(address);
        return address;
    }

    @AfterEach
    void restore() throws IllegalAccessException {
        for (var entry : saved.entrySet()) entry.getKey().set(null, entry.getValue());
        for (long address : nativeArrays) MemoryUtil.nmemFree(address);
    }

    @Test
    void lateOpaqueIndexUploadCannotBeReplacedByASequentialFaceList() throws ReflectiveOperationException {
        int l = Terrain.solidIndex;
        SectionData d = new SectionData();
        d.qbins[l] = new byte[]{1, 30};
        assertTrue(Occlusion.canFilter(d, l, false));
        d.iStart[l] = 123456;
        d.iCount[l] = d.iValid[l] = 12;
        assertFalse(Occlusion.canFilter(d, l, false));
        assertFalse(Occlusion.canFilter(d, l, true));
        d.lastIndices[l] = new byte[24];
        assertTrue(Occlusion.canFilter(d, l, true));
        assertFalse(Occlusion.canFilter(d, l, false));

        // A stale band selection waiting for an in-place patch must force a fresh batch instead.
        d.drawMask[l] = 1 << 30;
        d.skipStart[l] = 90000;
        d.skipCount[l] = 6;
        set("secs", new SectionData[]{d});
        set("secCount", 1);
        set("patches", new int[]{0, l});
        set("patchCount", 2);
        set("cmdsDirty", false);
        set("posFirst", new int[][]{{0}});
        set("posCount", new int[][]{{1}});
        long command = set("solidTpl", allocate(20));
        MemoryUtil.memPutInt(command, d.iCount[l]);
        MemoryUtil.memPutInt(command + 8, d.iStart[l]);
        var patch = Occlusion.class.getDeclaredMethod("applyPatches");
        patch.setAccessible(true);
        assertEquals(false, patch.invoke(null));
        assertEquals(12, MemoryUtil.memGetInt(command));
        assertEquals(123456, MemoryUtil.memGetInt(command + 8));

        d.qbins[l] = null;
        d.vCount[l] = 4 * (Occlusion.PREFIX_QUADS + 1);
        assertFalse(Occlusion.canFilter(d, l, false));
    }

    @Test
    void pausedTestKeepsFogAndRestoresTheSameBoxesWhenTheCameraHasMoved() throws ReflectiveOperationException {
        Random random = new Random(38073);
        int n = set("secCount", 512);
        for (String name : new String[]{"acx", "acy", "acz", "aex", "aey", "aez"}) set(name, Double.NaN);
        set("boxPasses", 0L);
        int[] x = set("ox", new int[n]);
        int[] y = set("oy", new int[n]);
        int[] z = set("oz", new int[n]);
        boolean[] has = set("uHas", new boolean[n]);
        float[] bounds = set("uB", new float[6 * n]);
        boolean[] fog = set("fogA", new boolean[n]);
        boolean[] forced = set("forcedA", new boolean[n]);
        set("lFogEnd", 130f);
        set("secBoxCap", n);
        long boxes = set("secBoxes", allocate(n * 32));
        for (int i = 0; i < n; i++) {
            x[i] = (random.nextInt(21) - 10) * 16;
            y[i] = (random.nextInt(21) - 10) * 16;
            z[i] = (random.nextInt(21) - 10) * 16;
            has[i] = i % 9 != 0;
            for (int j = 0; j < 6; j++) bounds[i * 6 + j] = random.nextFloat() + (j < 3 ? 0 : 15);
        }
        for (int mode = 0; mode < 3; mode++) {
            set("lFog", mode != 0);
            set("lFogSphere", mode == 2);
            set("lTest", true);
            assertTrue(Occlusion.updateBoxes(true, true, .5, 1, 2, .6, 1, 2.5));
            boolean[] expectedFog = fog.clone();
            boolean[] expectedForced = forced.clone();
            byte[] expected = new byte[n * 32];
            MemoryUtil.memByteBuffer(boxes, expected.length).get(expected);

            // Pause at another anchor, then move to the reference anchor with the test still paused.
            assertFalse(Occlusion.updateBoxes(true, false, 100, 3, 0, 100, 3, 0));
            set("lTest", false);
            MemoryUtil.memSet(boxes, 0, expected.length);
            Arrays.fill(forced, false);
            Arrays.fill(fog, false);
            long passes = Occlusion.boxPasses;
            assertFalse(Occlusion.updateBoxes(true, false, .5, 1, 2, .6, 1, 2.5));
            assertEquals(passes + (mode == 0 ? 0 : 1), Occlusion.boxPasses);
            assertArrayEquals(expectedFog, fog);
            for (int i = 0; i < expected.length; i += 8) assertEquals(0L, MemoryUtil.memGetLong(boxes + i));
            assertTrue(Occlusion.updateBoxes(false, true, 2, 3, 1, 2, 3, 1));
            assertArrayEquals(expectedForced, forced);
            assertArrayEquals(expectedFog, fog);
            byte[] actual = new byte[expected.length];
            MemoryUtil.memByteBuffer(boxes, actual.length).get(actual);
            assertArrayEquals(expected, actual);
            set("lTest", true);
            assertFalse(Occlusion.updateBoxes(false, true, 2, 3, 1, 2, 3, 1));
        }
    }

    @Test
    void duplicateFeedbackStopsOnlyForConsecutiveUnchangedViews() {
        var feedback = new Occlusion.Feedback();
        var projection = new Matrix4f();
        var view = new Matrix4f();
        int samples = 0;
        for (int i = 0; i < 256; i++) {
            if (feedback.needed(i, false, false, projection, view)) samples++;
            assertEquals(1 + i / 8, samples);
        }
        assertEquals(32, samples);
        assertTrue(feedback.needed(256, false, false, projection, view));
        assertFalse(feedback.needed(257, false, false, new Matrix4f(projection), new Matrix4f(view)));
        // Reusing and mutating the very same matrix objects must wake the sampler.
        assertTrue(feedback.needed(258, false, false, projection.m00(Math.nextUp(1f)), view));
        assertTrue(feedback.needed(259, false, false, projection, view.translate(1f, 0, 0)));
        assertTrue(feedback.needed(260, true, false, projection, view));
        assertTrue(feedback.needed(262, false, false, projection, view));
        for (int frame = 263; frame < 308; frame++) {
            assertTrue(feedback.needed(frame, false, true, projection, view));
        }
    }

    @Test
    void everyDrawRangeIsInThePrefixEvenForSectionsWithoutSolids() throws ReflectiveOperationException {
        int n = 257, layers = Terrain.LAYERS, stride = 8 * layers;
        Random random = new Random(312419);
        boolean[] owned = Terrain.owned;
        var sections = set("secs", new SectionData[n]);
        Arrays.setAll(sections, i -> new SectionData());
        var fog = set("fogA", new boolean[n]);
        var forced = set("forcedA", new boolean[n]);
        var direct = set("phase1", new boolean[n]);
        int[] index = set("testIndex", new int[n]);
        int[][] first = set("posFirst", new int[layers + 1][n]);
        int[][] count = set("posCount", new int[layers + 1][n]);
        int[] bases = set("listBase", new int[layers + 1]);
        var batches = set("batches", new Terrain.Batches[layers + 1]);
        for (int li = 0; li <= layers; li++) {
            batches[li] = new Terrain.Batches();
            batches[li].size = 1;
            Arrays.setAll(first[li], i -> i);
            Arrays.fill(count[li], 1);
            if (li > 0) bases[li] = (li - 1) * n;
        }
        // Non-solid-only sections are also candidates. The solid template contains every even index.
        int solids = (n + 1) / 2;
        int[] ordered = set("solidSec", new int[solids]);
        Arrays.setAll(ordered, i -> 2 * i);
        Arrays.setAll(first[0], i -> i / 2);
        Arrays.setAll(count[0], i -> 1 - (i & 1));
        set("solidEntries", solids);
        set("tplBatches", 1);
        set("tplStart", new int[]{0});
        set("tplN", new int[]{solids});
        set("solidTpl", allocate(solids * 20));
        long commands = set("cmds", allocate(n * layers * 20));
        set("secCount", n);
        set("rangeStride", stride);
        set("rangeCap", n);
        set("solidPatched", false);
        set("cmdsDirty", false);
        set("maxRun", 0);
        set("testCap", n);
        set("tested", 0);
        set("candidates", 0);
        set("rotation", 0);
        set("fogCulled", 0);
        set("lFog", true);
        long list = set("testList", allocate(n * 4));
        long ranges = set("ranges", allocate(n * stride));
        var classify = Occlusion.class.getDeclaredMethod("testPass", boolean.class);
        var build = Occlusion.class.getDeclaredMethod("instances", int.class);
        var candidates = Occlusion.class.getDeclaredField("candidates");
        var tested = Occlusion.class.getDeclaredField("tested");
        for (var member : new java.lang.reflect.AccessibleObject[]{classify, build, candidates, tested}) member.setAccessible(true);
        try {
            Terrain.owned = new boolean[layers];
            Arrays.fill(Terrain.owned, true);
            int refreshMask = 32 - 1;
            for (int pass = 1; pass <= 96; pass++) {
                int expectedCandidates = 0, expectedRefresh = 0;
                for (int i = 0; i < n; i++) {
                    sections[i].visibleHint = pass == 1 || pass >= 4 && random.nextBoolean();
                    fog[i] = pass == 3 || pass >= 4 && random.nextInt(8) == 0;
                    forced[i] = pass >= 4 && random.nextInt(8) == 0;
                    if (fog[i] || forced[i]) continue;
                    if (!sections[i].visibleHint) expectedCandidates++;
                    else if (((i + pass) & refreshMask) == 0) expectedRefresh++;
                }
                int solidDraws = (int) classify.invoke(null, true);
                build.invoke(null, solidDraws);
                int prefix = candidates.getInt(null), total = tested.getInt(null);
                assertEquals(expectedCandidates, prefix);
                assertEquals(expectedRefresh, total - prefix);
                // DeviceTerrain can defer resetting instances until after phase 1 only when every
                // switched draw is outside that span, starts disabled and belongs to exactly one test.
                boolean[] claimed = new boolean[n * layers];
                for (int t = 0; t < total; t++) {
                    int i = MemoryUtil.memGetInt(list + 4L * t);
                    assertEquals(t, index[i]);
                    assertFalse(fog[i] || forced[i]);
                    assertEquals(t >= prefix, direct[i]);
                    for (int l = 0; l < layers; l++) {
                        long at = ranges + (long) stride * t + 8L * l;
                        boolean valid = t < prefix && (l != Terrain.solidIndex || i % 2 == 0);
                        assertEquals(valid ? 1 : 0, MemoryUtil.memGetInt(at + 4));
                        if (valid) {
                            int command = MemoryUtil.memGetInt(at);
                            assertTrue(command >= solidDraws && command < claimed.length);
                            assertFalse(claimed[command]);
                            claimed[command] = true;
                            assertEquals(0, MemoryUtil.memGetInt(commands + 20L * command + 4));
                        }
                    }
                }
            }
        } finally {
            Terrain.owned = owned;
        }
    }

    @Test
    void stableBatchOrderAndRangesSurviveChangingSolidPhases() throws ReflectiveOperationException {
        final int n = 4096, groups = 37;
        Random random = new Random(60902);
        Terrain.Draws draws = Terrain.Draws.get();
        long template = set("solidTpl", allocate(3 * n * 20));
        long commands = set("cmds", allocate((3 * n + 1) * 20));
        long ranges = set("ranges", allocate(n * 40));
        set("secCount", n);
        set("rangeStride", 40);
        set("solidPatched", false);
        set("maxRun", 0);
        int[] first = set("posFirst", new int[1][n])[0];
        int[] count = set("posCount", new int[1][n])[0];
        int[] ordered = set("solidSec", new int[3 * n]);
        boolean[] visible = set("phase1", new boolean[n]);
        int[] testIndex = set("testIndex", new int[n]);
        int[] source = new int[3 * n];
        int[] starts = set("tplStart", new int[groups]);
        int[] sizes = set("tplN", new int[groups]);
        set("tplBatches", groups);
        int phase2 = Terrain.solidIndex + 1;
        var batches = set("batches", new Terrain.Batches[phase2 + 1]);
        Terrain.Batches a = batches[0] = new Terrain.Batches();
        Terrain.Batches b = batches[phase2] = new Terrain.Batches();
        a.size = b.size = groups;
        int[] base = set("listBase", new int[phase2 + 1]);
        SectionData[] sections = set("secs", new SectionData[n]);
        Arrays.setAll(sections, i -> new SectionData());
        boolean[] fog = set("fogA", new boolean[n]);
        boolean[] forced = set("forcedA", new boolean[n]);
        set("testList", allocate(n * 4));
        set("testCap", n);
        set("tested", 0);
        set("candidates", 0);
        set("rotation", 0);
        set("fogCulled", 0);
        set("lFog", true);
        var classify = Occlusion.class.getDeclaredMethod("testPass", boolean.class);
        classify.setAccessible(true);
        var split = Occlusion.class.getDeclaredMethod("solidPhases", int.class);
        split.setAccessible(true);
        for (int mode = 0; mode < 4; mode++) {
            draws.reset();
            boolean byPage = (mode & 1) != 0;
            Arrays.fill(count, 0);
            Arrays.fill(sizes, 0);
            for (int i = 0; i < n; i++) {
                int section = mode < 2 ? i : n - 1 - i;
                int batch = random.nextInt(groups);
                int run = random.nextInt(4);
                for (int j = 0; j < run; j++) {
                    source[draws.size] = section;
                    draws.add(random.nextInt(5000) * 6, random.nextInt(500000) * 4L, draws.size);
                    draws.batch(draws.size - 1, batch);
                    sizes[batch]++;
                }
            }
            set("solidEntries", draws.size);
            for (int i = 1; i < groups; i++) starts[i] = starts[i - 1] + sizes[i - 1];
            Occlusion.writeCommands(template, draws, byPage, source, starts.clone(), first, count, ordered);

            // Reference traversal scans every source entry once per batch, preserving encounter order.
            int[] runs = new int[n];
            int pos = 0;
            for (int group = 0; group < groups; group++) {
                for (int i = 0; i < draws.size; i++) {
                    if (draws.batchOf(i) != group) continue;
                    int section = source[i];
                    assertEquals(section, ordered[pos]);
                    assertEquals(pos, first[section] + runs[section]++);
                    long p = template + pos++ * 20L;
                    assertEquals(draws.count(i), MemoryUtil.memGetInt(p));
                    assertEquals(0, MemoryUtil.memGetInt(p + 4));
                    assertEquals(draws.offset(i) / 4, MemoryUtil.memGetInt(p + 8));
                    assertEquals(i, MemoryUtil.memGetInt(p + 12));
                    assertEquals(byPage ? section : 0, MemoryUtil.memGetInt(p + 16));
                }
            }
            assertArrayEquals(runs, count);
            EarlyDepth plan = set("earlyDepth", new EarlyDepth());
            plan.order = new int[draws.size];
            plan.outside = new boolean[draws.size];
            Arrays.setAll(plan.order, i -> i);
            for (int group = 0; group < groups; group++) {
                int end = starts[group] + sizes[group];
                for (int i = starts[group]; i < end; i++) {
                    if (count[ordered[i]] != 1) continue;
                    if (i % 3 == 0) plan.outside[i] = true;
                    else if (i + 1 < end && count[ordered[i + 1]] == 1) {
                        plan.order[i] = i + 1;
                        plan.order[i + 1] = i;
                        i++;
                    }
                }
            }
            for (int pass = 0; pass < 6; pass++) {
                // A change of shader can restore the original order without rebuilding the template.
                boolean active = mode >= 2 && pass != 4;
                set("earlyDepth", active ? plan : null);
                // No test, all tested, all fogged, then mixed phases. The following layer must stay untouched.
                long nextLayer = commands + 20L * draws.size;
                MemoryUtil.memSet(nextLayer, 0x5A, 20);
                MemoryUtil.memSet(ranges, 0, n * 40L);
                int direct = 0;
                for (int i = 0; i < n; i++) {
                    fog[i] = pass == 2 || pass >= 3 && random.nextBoolean();
                    forced[i] = pass >= 3 && random.nextBoolean();
                    sections[i].visibleHint = pass >= 3 && random.nextBoolean();
                    if (!fog[i] && (pass == 0 || forced[i] || sections[i].visibleHint)) direct += runs[i];
                }
                int classified = (int) classify.invoke(null, pass != 0);
                assertEquals(direct, classified);
                split.invoke(null, classified);
                assertEquals(direct, base[phase2]);
                int aPos = 0, bPos = 0;
                for (int group = 0; group < groups; group++) {
                    assertEquals(aPos, a.start[group]);
                    assertEquals(bPos, b.start[group]);
                    for (int at = starts[group]; at < starts[group] + sizes[group]; at++) {
                        int j = active ? plan.order[at] : at;
                        int section = ordered[j];
                        if (!visible[section] && testIndex[section] < 0) continue;
                        int index = visible[section] ? aPos++ : direct + bPos++;
                        long p = commands + 20L * index;
                        assertEquals(visible[section] ? 1 : 0, MemoryUtil.memGetInt(p + 4));
                        assertEquals(active && plan.outside[j] ? 0 : MemoryUtil.memGetInt(template + 20L * j), MemoryUtil.memGetInt(p));
                        for (int word = 8; word < 20; word += 4) {
                            assertEquals(MemoryUtil.memGetInt(template + 20L * j + word), MemoryUtil.memGetInt(p + word));
                        }
                        if (!visible[section]) {
                            long r = ranges + 40L * testIndex[section] + Terrain.solidIndex * 8L;
                            assertEquals(index, MemoryUtil.memGetInt(r) + j - first[section]);
                            assertEquals(runs[section], MemoryUtil.memGetInt(r + 4));
                        }
                    }
                    assertEquals(aPos, a.start[group] + a.n[group]);
                    assertEquals(bPos, b.start[group] + b.n[group]);
                }
                assertEquals(direct, aPos);
                assertTrue(aPos + bPos <= draws.size);
                for (int word = 0; word < 20; word += 4) assertEquals(0x5A5A5A5A, MemoryUtil.memGetInt(nextLayer + word));
                assertArrayEquals(runs, count);
            }
        }
        draws.reset();
    }
}
