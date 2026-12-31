package ee.vance.antimatter.join;

import ee.vance.antimatter.boot.BootClock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Measures the waits of joining, respawning, changing dimension and leaving, on the boot probe's world timeline,
 * plus chunk packet to visible latency during play. Measurement only: reads state, changes nothing.
 *
 * <p>Marks (seconds from the start of each level timeline): player chunk received and lit, the player's section
 * meshed, level ready, loading screen closed, first world frame drawn, the 5x5 chunks around the player meshed
 * ({@code view.near}) and everything in view meshed with no chunk arriving for a second ({@code view.all}).
 */
public final class JoinProbe {
    private static final int NEAR = 2;
    private static final double LEVEL_CHECK_LIMIT_S = 120;
    private static final long EXPIRE_NS = 30_000_000_000L;

    // Per level timeline state (render thread).
    private static double seenTimeline = -2;
    private static boolean litNine;
    private static double allSince = -1;
    private static long lastChunkNs;
    private static int chunksThisLevel;
    private static final LongOpenHashSet LIT = new LongOpenHashSet();

    // Chunk packet to visible.
    private record Pending(long handledNs, long serverNs, long[] lit) {
    }

    private static final Long2ObjectOpenHashMap<Pending> PENDING = new Long2ObjectOpenHashMap<>();
    private static final List<float[]> DONE = new ArrayList<>();

    private JoinProbe() {
    }

    public static boolean on() {
        return JoinMarks.on();
    }

    /** A new level timeline: join, respawn, dimension change. */
    public static void beginLevel(String kind) {
        JoinMarks.beginLevel(kind);
    }

    /** The timeline of leaving a world. */
    public static void beginLeave(String kind) {
        if (!on()) {
            return;
        }
        BootClock.worldBegin(kind);
        JoinMarks.levelActive = false;
        JoinMarks.awaitRespawnPacket = false;
    }

    private static void resetLevel() {
        java.util.Arrays.fill(COST, 0);
        timelineFrames = 0;
        litNine = false;
        allSince = -1;
        chunksThisLevel = 0;
        LIT.clear();
    }

    public static void mark(String name) {
        if (on()) {
            BootClock.world(name);
        }
    }

    /** Client: respawn packet (new level or new player). On a remote server this starts the timeline. */
    public static void respawnPacket() {
        if (!on()) {
            return;
        }
        if (!JoinMarks.awaitRespawnPacket) {
            beginLevel("respawn or dimension change");
        }
        JoinMarks.awaitRespawnPacket = false;
        mark("client.respawnPacket");
    }

    /** Client: a world is being left (pause menu Save and Quit, disconnect). */
    public static void leaving() {
        if (!on()) {
            return;
        }
        if (!BootClock.worldKind().startsWith("leave")) {
            beginLeave("leave");
        }
        mark("client.disconnect");
    }

    /** Client marks of leaving, only on a leave timeline (vanilla also disconnects before every world load). */
    public static void leaveMark(String name) {
        if (on() && BootClock.worldKind().startsWith("leave")) {
            mark(name);
        }
    }

    public static void titleShown() {
        if (on() && BootClock.worldKind().startsWith("leave")) {
            mark("title");
        }
    }

    // ------------------------------------------------------------------ hooks from mixins

    /** handleLevelChunkWithLight, render thread, after the chunk data went in. */
    public static void chunkHandled(int x, int z) {
        if (!on()) {
            return;
        }
        long now = System.nanoTime();
        lastChunkNs = now;
        chunksThisLevel++;
        Minecraft mc = Minecraft.getInstance();
        if (JoinMarks.levelActive && mc.player != null && mc.player.chunkPosition().x == x && mc.player.chunkPosition().z == z && BootClock.worldHas("client.position")) {
            mark("client.playerChunk");
        }
    }

    /** enableChunkLight: the chunk's light is in, its sections may be meshed from now on. */
    public static void chunkLit(int x, int z) {
        if (!on()) {
            return;
        }
        long key = ChunkPos.asLong(x, z);
        Pending p = PENDING.get(key);
        if (p != null && p.lit[0] == 0) {
            p.lit[0] = System.nanoTime();
        }
        if (!JoinMarks.levelActive) {
            return;
        }
        LIT.add(key);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && BootClock.worldHas("client.position")) {
            ChunkPos c = mc.player.chunkPosition();
            if (c.x == x && c.z == z) {
                mark("client.playerChunkLit");
            }
        }
    }

    /** A mesh event for a section: marked when it is the section the player stands in. */
    public static void sectionEvent(BlockPos origin, String name) {
        if (!on() || !JoinMarks.levelActive || BootClock.worldHas(name)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || !BootClock.worldHas("client.position")) {
            return;
        }
        BlockPos b = p.blockPosition();
        if (b.getX() >> 4 == origin.getX() >> 4 && b.getY() >> 4 == origin.getY() >> 4 && b.getZ() >> 4 == origin.getZ() >> 4) {
            mark(name);
        }
    }

    /** First position packet of a level timeline. */
    public static void position() {
        if (JoinMarks.levelActive) {
            mark("client.position");
        }
    }

    // Render thread time during a level timeline: chunk packets, light, section scheduling and uploads, whole renderLevel, frames.
    private static final String[] COST_NAMES = {"chunk packets", "light", "mesh scheduling and uploads", "renderLevel", "frames"};
    private static final long[] COST = new long[5];
    private static long costT0;
    private static long levelT0;
    private static long timelineFrames;

    public static void costBegin() {
        // Join window only: outside it these timers cost no clock read.
        costT0 = JoinMarks.levelActive ? System.nanoTime() : 0;
    }

    public static void costEnd(int i) {
        if (JoinMarks.levelActive && costT0 != 0) {
            COST[i] += System.nanoTime() - costT0;
        }
        costT0 = 0;
    }

    public static void levelBegin() {
        levelT0 = JoinMarks.levelActive ? System.nanoTime() : 0;
    }

    public static void levelEnd() {
        if (JoinMarks.levelActive && levelT0 != 0) {
            COST[3] += System.nanoTime() - levelT0;
        }
    }

    private static String costLine() {
        StringBuilder b = new StringBuilder("render thread during this load: " + timelineFrames + " frames");
        for (int i = 0; i < COST.length; i++) {
            b.append(String.format(", %s %.0f ms", COST_NAMES[i], COST[i] / 1e6));
        }
        return b.toString();
    }

    private static long lastFrameNs;

    /** Render thread, start of every frame (runTick HEAD). */
    public static void frameStart(Minecraft mc) {
        if (!on()) {
            return;
        }
        if (JoinMarks.levelActive) {
            long now = System.nanoTime();
            if (lastFrameNs != 0 && now - lastFrameNs < 10_000_000_000L) {
                COST[4] += now - lastFrameNs;
                timelineFrames++;
            }
            lastFrameNs = now;
        }
        if (JoinMarks.levelActive && BootClock.worldElapsed() > LEVEL_CHECK_LIMIT_S) {
            // The view never settled (the player kept moving): stop checking.
            JoinMarks.levelActive = false;
        }
        if (JoinMarks.levelActive && mc.level != null && mc.player != null) {
            double t = BootClock.worldStart();
            if (t != seenTimeline) {
                seenTimeline = t;
                resetLevel();
            }
            levelChecks(mc);
        }
        if (mc.level != null && !PENDING.isEmpty()) {
            latencyChecks(mc);
        }
    }

    /** Render thread, end of every frame (runTick TAIL, after the swap). */
    public static void frameEnd(Minecraft mc) {
        if (!on() || !JoinMarks.levelActive) {
            return;
        }
        if (mc.screen == null && mc.level != null && BootClock.worldHas("client.levelReady") && !BootClock.worldHas("client.firstWorldFrame")) {
            mark("client.firstWorldFrame");
        }
    }

    /** setScreen: the loading terrain screen goes away. */
    public static void screenChange(Minecraft mc, Object next) {
        if (on() && JoinMarks.levelActive && mc.screen instanceof ReceivingLevelScreen && !(next instanceof ReceivingLevelScreen)) {
            mark("client.screenClosed");
        }
    }

    private static void levelChecks(Minecraft mc) {
        if (JoinMarks.awaitRespawnPacket) {
            return;
        }
        BlockPos pos = mc.player.blockPosition();
        boolean positioned = BootClock.worldHas("client.position");
        if (!positioned) {
            return;
        }
        ChunkPos c = new ChunkPos(pos);
        if (!BootClock.worldHas("client.playerChunk") && mc.level.getChunkSource().hasChunk(c.x, c.z)) {
            mark("client.playerChunk");
        }
        if (!litNine) {
            boolean all = true;
            for (int dx = -1; dx <= 1 && all; dx++) {
                for (int dz = -1; dz <= 1 && all; dz++) {
                    all = LIT.contains(ChunkPos.asLong(c.x + dx, c.z + dz));
                }
            }
            if (all) {
                litNine = true;
                mark("client.lit3x3");
            }
        }
        if (!BootClock.worldHas("client.playerSection") && (mc.level.isOutsideBuildHeight(pos.getY()) || mc.levelRenderer.isSectionCompiled(pos))) {
            mark("client.playerSection");
        }
        if (!BootClock.worldHas("view.near") && nearMeshed(mc, pos)) {
            mark("view.near");
        }
        if (!BootClock.worldHas("view.all") && BootClock.worldHas("client.levelReady")) {
            boolean done = mc.levelRenderer.hasRenderedAllSections() && mc.level.isLightUpdateQueueEmpty() && chunksThisLevel > 0;
            double now = BootClock.now();
            if (!done) {
                allSince = -1;
            } else if (allSince < 0) {
                allSince = now;
            }
            if (allSince >= 0 && now - allSince >= 0.5 && System.nanoTime() - lastChunkNs > 1_000_000_000L) {
                BootClock.worldAt("view.all", allSince);
                BootClock.world("view.all.confirmed");
                ee.vance.antimatter.core.Log.info("join probe " + BootClock.worldKind() + ": " + costLine());
                JoinMarks.levelActive = false;
            }
        }
    }

    /** The 5x5 chunks around the player are in and their sections at the player's height (and one up and down) meshed. */
    private static boolean nearMeshed(Minecraft mc, BlockPos pos) {
        ChunkPos c = new ChunkPos(pos);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -NEAR; dx <= NEAR; dx++) {
            for (int dz = -NEAR; dz <= NEAR; dz++) {
                if (!mc.level.getChunkSource().hasChunk(c.x + dx, c.z + dz)) {
                    return false;
                }
                for (int dy = -16; dy <= 16; dy += 16) {
                    int y = pos.getY() + dy;
                    if (mc.level.isOutsideBuildHeight(y)) {
                        continue;
                    }
                    m.set((c.x + dx) * 16 + 8, y, (c.z + dz) * 16 + 8);
                    if (!mc.levelRenderer.isSectionCompiled(m)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ chunk packet to visible

    private static void latencyChecks(Minecraft mc) {
        long now = System.nanoTime();
        int checked = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        var it = PENDING.long2ObjectEntrySet().fastIterator();
        while (it.hasNext() && checked < 512) {
            var e = it.next();
            checked++;
            long key = e.getLongKey();
            Pending p = e.getValue();
            int x = ChunkPos.getX(key);
            int z = ChunkPos.getZ(key);
            LevelChunk chunk = mc.level.getChunkSource().getChunk(x, z, false);
            if (chunk == null || now - p.handledNs > EXPIRE_NS) {
                it.remove();
                continue;
            }
            int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8);
            y = Math.max(mc.level.getMinBuildHeight(), Math.min(mc.level.getMaxBuildHeight() - 1, y));
            m.set(x * 16 + 8, y, z * 16 + 8);
            if (mc.levelRenderer.isSectionCompiled(m)) {
                it.remove();
                DONE.add(new float[]{
                        (now - p.handledNs) / 1e6f,
                        p.serverNs == 0 ? -1 : (p.handledNs - p.serverNs) / 1e6f,
                        p.lit[0] == 0 ? -1 : (p.lit[0] - p.handledNs) / 1e6f
                });
            }
        }
    }
}
