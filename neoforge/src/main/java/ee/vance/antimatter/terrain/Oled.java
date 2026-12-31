package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.machine.Machine;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * OLED world ({@code terrain.oled}): terrain the player cannot see costs nothing until it could become visible.
 *
 * <p>Vanilla already builds only sections in this frame's visible list (the cave graph walked from the camera's
 * section, cut by the frustum), but a mesh, once built, stays in memory until its section leaves render distance, and
 * nothing is built before it enters the view, so turning into terrain that was never in view shows holes for a few
 * frames. Here:
 * <ul>
 *   <li><b>Wake</b>: sections of the graph inside the predicted view are built ahead: the view widened by a margin,
 *       swept along the turn (angular velocity times the measured build latency), the widest field of view the
 *       player can reach soon (sprint, potions, zoom released), third person (the next F5 view), movement (the cone
 *       apex moves along the velocity). After a teleport, respawn, dimension change or full reload every section of
 *       the graph wakes (nearest first). Sections that enter the view without a mesh are built first by
 *       {@code chunks.buildOrder}.</li>
 *   <li><b>Sleep</b>: a section that was neither in view nor in the predicted view for a while gives its mesh memory
 *       back (store ranges and CPU copies), least recently seen first: always after {@code terrain.oledIdleSeconds},
 *       sooner while the meshes exceed the budget (from the machine's video and system memory). It keeps its
 *       visibility through faces, so the cave graph is unchanged; it is marked dirty and rebuilt when it wakes.</li>
 *   <li><b>Measured</b>: holes in view each frame (sections in the frustum and the graph with no mesh), split into
 *       holes this feature caused (evicted, not rebuilt yet) and holes vanilla has too (never built).</li>
 * </ul>
 * Exact where the player looks: what is drawn is unchanged; only when meshes exist changes.
 */
public final class Oled {
    private Oled() {
    }

    // ------------------------------------------------------------------ state (render thread)

    private static final long T0 = System.nanoTime();
    private static int frame;
    private static long nowMs;
    private static long lastNs;
    private static double frameSec = 1 / 60.0;

    // camera and its motion
    private static double camX;
    private static double camY;
    private static double camZ;
    private static float yaw;
    private static float pitch;
    private static double yawRate;
    private static double pitchRate;
    private static double turnPeak;
    private static double velX;
    private static double velY;
    private static double velZ;
    private static double fovY = 70;
    private static double aspect = 16 / 9.0;
    private static double fovRate;
    private static double fovRecent;
    private static boolean haveCamera;
    private static CameraType cameraType = CameraType.FIRST_PERSON;
    private static double eyeX;
    private static double eyeY;
    private static double eyeZ;
    private static double lookX;
    private static double lookY;
    private static double lookZ;
    private static double zoom = 4;
    private static final double REST = 1e-6;
    private static double lastM11 = Double.NaN;
    private static double lastFy = 70;
    private static Object lastLevel;
    private static Object lastPlayer;

    // full fill after teleport, respawn, dimension change, reload
    private static long fillUntilMs;
    private static long fillSinceMs;
    private static String fillWhy = "";
    private static int fillQuiet;

    // build latency (scheduled to published), seconds
    private static double latency = 0.15;

    // scan
    private static Frustum view;
    private static final WakeTest WAKE = new WakeTest();
    private static final ObjectArrayList<RenderSection> WAKE_LIST = new ObjectArrayList<>(8192);
    private static float scanYaw;
    private static float scanPitch;
    private static double scanX;
    private static double scanY;
    private static double scanZ;
    private static double scanFov;

    // sleep sweep
    private static int sweepAt;
    private static long sweepBytes;
    private static long sweepCpuBytes;
    private static int sweepResident;
    private static final ArrayList<RenderSection> CANDIDATES = new ArrayList<>();
    private static final ArrayList<RenderSection> EVICT = new ArrayList<>();
    private static int evictAt;
    private static long residentBytes;
    private static long residentCpuBytes;
    private static int residentSections;
    private static long sweepUnseenBytes;
    /** Resident store bytes of sections out of the (predicted) view for at least a second. */
    private static long residentUnseenBytes;

    // ------------------------------------------------------------------ stats

    public static final class Stats {
        public long frames;
        public long scans;
        /** Scans answered from the last scan's list: camera, view and graph unchanged since it. */
        public long rewalks;
        public long scanNs;
        public long scheduleNs;
        public long wakeBuilds;
        public long fillBuilds;
        public long fills;
        public long evictions;
        public long evictedBytes;
        public long rewakes;
        public long builds;
        /** Builds scheduled for a section that is not in this frame's visible list (what vanilla never does). */
        public long tasksOutOfView;
        public long tasks;
        public long sweepNs;
        public long countNs;
        public int lastWake;
        public int lastCones;
        public boolean lastAll;
        // holes in view
        public long holeFramesEvicted;
        public long holeSectionsEvicted;
        public long holeFramesNew;
        public long holeSectionsNew;
        public int frameInView;
    }

    public static final Stats STATS = new Stats();

    public static void resetStats() {
        Stats s = STATS;
        s.frames = s.scans = s.rewalks = s.scanNs = s.scheduleNs = s.wakeBuilds = s.fillBuilds = s.fills = 0;
        s.evictions = s.evictedBytes = s.rewakes = s.builds = s.sweepNs = s.countNs = 0;
        s.tasks = s.tasksOutOfView = 0;
        s.holeFramesEvicted = s.holeSectionsEvicted = s.holeFramesNew = s.holeSectionsNew = 0;
    }

    private static boolean on() {
        return Feature.TERRAIN_OLED.on();
    }

    // ------------------------------------------------------------------ worker side: eviction generations

    private static final ThreadLocal<int[]> TASK_GEN = ThreadLocal.withInitial(() -> new int[]{-1});

    /** Worker, around a rebuild task's doTask: the generation its meshes carry. */
    public static int enterTask(int gen) {
        int[] g = TASK_GEN.get();
        int old = g[0];
        g[0] = gen;
        return old;
    }

    public static void exitTask(int old) {
        TASK_GEN.get()[0] = old;
    }

    /** Worker, uploadSectionLayer HEAD: stamp the mesh with the generation of the build that made it. */
    public static void stamp(MeshData mesh) {
        if (mesh instanceof OledMesh m) {
            m.antimatter$oledGen(TASK_GEN.get()[0]);
        }
    }

    /** Render thread, before a section mesh goes into the store: a build from before the last eviction is stale. */
    static boolean staleUpload(RenderSection s, MeshData mesh) {
        if (!(mesh instanceof OledMesh m) || !(s instanceof OledSection os)) {
            return false;
        }
        int g = m.antimatter$oledGen();
        return g >= 0 && g != os.antimatter$oledGen();
    }

    // ------------------------------------------------------------------ section events

    /** Render thread: a rebuild task was made for {@code s}. */
    public static void taskMade(RenderSection s) {
        STATS.tasks++;
        if (((OledSection) s).antimatter$oledVisible() != visMark) {
            STATS.tasksOutOfView++;
        }
    }

    /** Any thread: a build of {@code s} published; {@code madeNs} when its task was made (0 = unknown). */
    public static void published(RenderSection s, long madeNs) {
        STATS.builds++;
        if (madeNs != 0) {
            double sec = (System.nanoTime() - madeNs) / 1e9;
            if (sec >= 0 && sec < 30) {
                // leans to the slow side: the horizon must cover most builds, not the median one
                latency += (sec > latency ? 0.2 : 0.03) * (sec - latency);
            }
        }
        if (s instanceof OledSection os && os.antimatter$oledEvicted()) {
            os.antimatter$oledEvicted(false);
            STATS.rewakes++;
        }
    }

    // ------------------------------------------------------------------ per frame

    /** Render thread, LevelRenderer.renderLevel HEAD: the camera, its motion and the projection. */
    public static void frame(Camera camera, Matrix4f projection, ClientLevel level) {
        try {
            long now = System.nanoTime();
            nowMs = (now - T0) / 1_000_000L;
            frame++;
            STATS.frames++;
            double dt = lastNs == 0 ? 1 / 60.0 : Math.min(0.25, Math.max(1e-4, (now - lastNs) / 1e9));
            lastNs = now;
            frameSec += 0.1 * (dt - frameSec);
            Minecraft mc = Minecraft.getInstance();
            Vec3 p = camera.getPosition();
            float y = camera.getYRot();
            float x = camera.getXRot();
            // projection: P11 = 1 / tan(fovY / 2), P00 = P11 / aspect
            double m00 = projection.m00();
            double m11 = projection.m11();
            if (m11 != lastM11) {
                lastM11 = m11;
                lastFy = m11 > 0 ? Math.toDegrees(2 * Math.atan(1 / m11)) : 70;
            }
            double fy = lastFy;
            if (m00 > 0 && m11 > 0) {
                aspect = m11 / m00;
            }
            Object player = mc.player;
            boolean jumped = haveCamera && (sq(p.x - camX) + sq(p.y - camY) + sq(p.z - camZ) > 48 * 48);
            if (level != lastLevel) {
                lastLevel = level;
                fill("dimension or world");
            } else if (player != lastPlayer && lastPlayer != null) {
                fill("respawn");
            } else if (jumped) {
                fill("teleport");
            }
            lastPlayer = player;
            boolean held = haveCamera && !jumped && p.x == camX && p.y == camY && p.z == camZ && y == yaw && x == pitch && fy == fovY
                    && yawRate == 0 && pitchRate == 0 && turnPeak == 0 && velX == 0 && velY == 0 && velZ == 0 && fovRate == 0;
            if (held) {
                // a camera that holds still with every rate at rest: the updates below would add exactly zero
            } else if (haveCamera && !jumped) {
                double a = 1 - Math.exp(-dt / 0.05);
                double dy = wrap(y - yaw) / dt;
                double dp = (x - pitch) / dt;
                yawRate += a * (dy - yawRate);
                pitchRate += a * (dp - pitchRate);
                double turn = Math.hypot(dy, dp);
                turnPeak = Math.max(turn, turnPeak * Math.exp(-dt / 0.3));
                double b = 1 - Math.exp(-dt / 0.1);
                velX += b * ((p.x - camX) / dt - velX);
                velY += b * ((p.y - camY) / dt - velY);
                velZ += b * ((p.z - camZ) / dt - velZ);
                double df = (fy - fovY) / dt;
                fovRate += a * (df - fovRate);
                // rates that decayed below any visible effect are put to rest, so a still camera stops paying for them
                // (10^-6 degrees or blocks per second: far below what moves a prediction cone across a section)
                if (Math.abs(yawRate) < REST && Math.abs(pitchRate) < REST && turnPeak < REST && Math.abs(fovRate) < REST
                        && Math.abs(velX) < REST && Math.abs(velY) < REST && Math.abs(velZ) < REST) {
                    yawRate = pitchRate = turnPeak = fovRate = velX = velY = velZ = 0;
                }
            } else {
                yawRate = pitchRate = turnPeak = velX = velY = velZ = fovRate = 0;
            }
            camX = p.x;
            camY = p.y;
            camZ = p.z;
            yaw = y;
            pitch = x;
            fovY = fy;
            // the widest view of the last half minute (speed potions, sprint): it can come back at any moment
            fovRecent = Math.max(fy, fovRecent - dt * Math.max(0, fovRecent - fy) / 30.0);
            haveCamera = true;
            cameraType = mc.options.getCameraType();
            Entity e = camera.getEntity();
            if (e != null && cameraType == CameraType.FIRST_PERSON) {
                // first person reads only the zoom (the F5 view's distance); eye and look feed the third person cones
                zoom = 4 * (e instanceof LivingEntity le ? Math.max(1, le.getScale()) : 1);
            } else if (e != null) {
                Vec3 eye = e.getEyePosition(camera.getPartialTickTime());
                Vec3 look = e.getViewVector(camera.getPartialTickTime());
                eyeX = eye.x;
                eyeY = eye.y;
                eyeZ = eye.z;
                lookX = look.x;
                lookY = look.y;
                lookZ = look.z;
                zoom = 4 * (e instanceof LivingEntity le ? Math.max(1, le.getScale()) : 1);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_OLED, t);
        }
    }

    /** Render thread: another camera (a shader pack's shadow pass) uses this section; it counts as seen. */
    static void keep(RenderSection s) {
        if (s instanceof OledSection os) {
            os.antimatter$oledSeen(nowMs);
        }
    }

    /** Render thread, setupRender HEAD: this frame's view frustum (not vanilla's widened copy). */
    public static void view(Frustum frustum) {
        view = frustum;
    }

    /** Everything in the graph wakes for a while, nearest first (teleport, respawn, dimension change, reload). */
    public static void fill(String why) {
        fillSinceMs = nowMs;
        fillUntilMs = nowMs + 20_000;
        fillWhy = why;
        fillQuiet = 0;
        STATS.fills++;
    }

    private static boolean filling() {
        return nowMs < fillUntilMs;
    }

    /** Seconds ahead the prediction must cover: a build's latency plus a few frames, within 0.08 to 1 s. */
    static double horizon() {
        return Math.max(0.08, Math.min(1.0, latency + 4 * frameSec + scanMs / 1000.0));
    }

    // ------------------------------------------------------------------ wake: build ahead of the view

    /**
     * Render thread, LevelRenderer.compileSections HEAD: refresh the predicted view, stamp what is in it, schedule
     * builds for its sections that need one and are not in the visible list (vanilla schedules those itself right
     * after), and give memory back from sections long out of it.
     */
    public static void wake(SectionOcclusionGraph graph, ObjectArrayList<RenderSection> visible, ViewArea area, ClientLevel level,
                            SectionRenderDispatcher dispatcher) {
        if (!haveCamera || graph == null || level == null || dispatcher == null) {
            return;
        }
        try {
            long now = nowMs;
            // The visible list is marked when it changed (applyFrustum refill, partial adds, clears), and at least
            // every 250 ms so its sections' seen times stay well inside every idle threshold (1 s and more). A still
            // camera does not walk thousands of sections every frame; readers compare marks, so membership is exact.
            long list = ee.vance.antimatter.frame.VisibleSections.stamp(visible);
            if (list != wakeList || now - wakeWalkMs >= 250) {
                wakeList = list;
                wakeWalkMs = now;
                int m = ++visMark;
                Object[] el = visible.elements();
                for (int i = 0, n = visible.size(); i < n; i++) {
                    OledSection os = (OledSection) el[i];
                    os.antimatter$oledVisible(m);
                    os.antimatter$oledSeen(now);
                }
            }
            lastGraph = graph;
            boolean on = on();
            if (on) {
                boolean fill = filling();
                if (sliceNodes != null && (fill || graph != sliceGraph)) {
                    sliceNodes = null; // a fill scans at once; a new graph object starts over
                }
                if (sliceNodes != null) {
                    continueScan();
                } else if (scanDue(fill)) {
                    if (unchangedSinceScan(fill, list)) {
                        rewalk();
                    } else {
                        scanList = list;
                        scanGraphEvents = graphEvents;
                        if (fill || !beginScan(graph)) {
                            scan(graph, fill);
                        }
                    }
                }
                schedule(level, dispatcher, fill);
            }
            if (area != null && Terrain.active()) {
                if ((frame & 15) == 0) {
                    storeBytes = Terrain.usedBytes(); // a few hundred regions: cheap
                }
                // the per-section sweep only runs when something may sleep
                if (on && (Config.oledIdleSeconds > 0 || storeBytes > budgetBytes() * 9 / 10)) {
                    sweep(area, on);
                    if (on) {
                        evictSome();
                    }
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_OLED, t);
        }
    }

    /** Marks of the visible list (see {@link #wake}); a section is in the current list when its mark equals this. */
    private static int visMark;
    private static long wakeList = Long.MIN_VALUE;
    private static long wakeWalkMs = -1;
    /** Graph events (a chunk loaded, a section compiled): the graph may have reached new sections. */
    private static volatile long graphEvents;
    private static long scanGraphEvents = -1;
    private static long scanList = Long.MIN_VALUE;

    /** SectionOcclusionGraph.onChunkLoaded and onSectionCompiled: the next scan walks the graph again. */
    public static void graphEvent() {
        graphEvents++;
    }

    /**
     * A scan would walk the same graph with the same test: camera, view and graph unchanged since the last scan. The
     * predicted view only narrows while the camera holds still (turn and FOV rates decay), so the last scan's list
     * holds every section a new scan would find.
     */
    private static boolean unchangedSinceScan(boolean fill, long list) {
        return !fill && !scanFill && cameraType == scanType && camX == scanX && camY == scanY && camZ == scanZ && yaw == scanYaw
                && pitch == scanPitch && fovY == scanFov && list == scanList && graphEvents == scanGraphEvents;
    }

    /** The last scan's list walked again: seen times and builds for sections that became dirty, no graph walk. */
    private static void rewalk() {
        long t0 = System.nanoTime();
        lastScanMs = nowMs;
        long now = nowMs;
        int m = visMark;
        TO_BUILD.clear();
        Object[] el = WAKE_LIST.elements();
        for (int i = 0, n = WAKE_LIST.size(); i < n; i++) {
            RenderSection s = (RenderSection) el[i];
            OledSection os = (OledSection) s;
            os.antimatter$oledSeen(now);
            if (s.isDirty() && os.antimatter$oledVisible() != m) {
                TO_BUILD.add(s);
            }
        }
        STATS.rewalks++;
        STATS.scanNs += System.nanoTime() - t0;
    }

    private static boolean scanDue(boolean fill) {
        if (cameraType != scanType || fill != scanFill) {
            return true;
        }
        long since = nowMs - lastScanMs;
        if (fill) {
            return since >= scanMs; // everything is awake: only newly reached graph sections to pick up
        }
        if (since >= 250) {
            return true;
        }
        // every 30 ms while the view moves (the horizon covers the gap), at once after a jump in FOV
        double turned = Math.abs(wrap(yaw - scanYaw)) + Math.abs(pitch - scanPitch);
        double moved = sq(camX - scanX) + sq(camY - scanY) + sq(camZ - scanZ);
        return Math.abs(fovY - scanFov) >= 5 || since >= scanMs && (turned >= 1.0 || moved >= 1.0 || Math.abs(fovY - scanFov) >= 0.5);
    }

    /**
     * Gap between scans while the view moves: 30 ms, longer when a scan is expensive (large render distances), so the
     * scan stays near 2% of the render thread; the horizon grows by the same gap.
     */
    private static long scanMs = 30;
    private static long lastScanMs = -1000;
    private static CameraType scanType = CameraType.FIRST_PERSON;
    private static boolean scanFill;

    private static final ArrayList<RenderSection> TO_BUILD = new ArrayList<>();

    private static void scan(SectionOcclusionGraph graph, boolean fill) {
        long t0 = System.nanoTime();
        lastScanMs = nowMs;
        scanType = cameraType;
        scanFill = fill;
        scanYaw = yaw;
        scanPitch = pitch;
        scanX = camX;
        scanY = camY;
        scanZ = camZ;
        scanFov = fovY;
        WAKE.setup(fill, Minecraft.getInstance().options.fov().get());
        ee.vance.antimatter.chunks.BuildOrder.soon = fill ? null : Soon.of();
        WAKE_LIST.clear();
        graph.addSectionsInFrustum(WAKE, WAKE_LIST);
        long now = nowMs;
        int f = visMark;
        TO_BUILD.clear();
        Object[] el = WAKE_LIST.elements();
        for (int i = 0, n = WAKE_LIST.size(); i < n; i++) {
            RenderSection s = (RenderSection) el[i];
            OledSection os = (OledSection) s;
            os.antimatter$oledSeen(now);
            if (s.isDirty() && os.antimatter$oledVisible() != f) {
                TO_BUILD.add(s); // graph order: breadth first from the camera, so nearest first
            }
        }
        STATS.scans++;
        STATS.lastWake = WAKE_LIST.size();
        STATS.lastCones = WAKE.cones;
        STATS.lastAll = WAKE.all;
        if (fill) {
            if (TO_BUILD.isEmpty()) {
                // the graph grows as its frontier builds: stop once nothing more needs a build for a while
                if (++fillQuiet >= 30 && now - fillSinceMs > 1500) {
                    fillUntilMs = now;
                }
            } else {
                fillQuiet = 0;
            }
        }
        long ns = System.nanoTime() - t0;
        STATS.scanNs += ns;
        scanMs = Math.max(30, Math.min(200, ns * 50 / 1_000_000L));
    }

    // ---- a scan spread over frames (moving camera): the graph's node table walked in time slices
    private static Object[] sliceNodes;
    private static SectionOcclusionGraph sliceGraph;
    private static int sliceAt;
    private static long sliceSpentNs;

    /** Starts a scan in slices; false when the graph's table cannot be read (then the caller scans at once). */
    private static boolean beginScan(SectionOcclusionGraph graph) {
        Object[] nodes = GraphNodes.of(graph);
        if (nodes == null) {
            return false;
        }
        long t0 = System.nanoTime();
        lastScanMs = nowMs;
        scanType = cameraType;
        scanFill = false;
        scanYaw = yaw;
        scanPitch = pitch;
        scanX = camX;
        scanY = camY;
        scanZ = camZ;
        scanFov = fovY;
        WAKE.setup(false, Minecraft.getInstance().options.fov().get());
        ee.vance.antimatter.chunks.BuildOrder.soon = Soon.of();
        WAKE_LIST.clear();
        sliceNodes = nodes;
        sliceGraph = graph;
        sliceAt = 0;
        sliceSpentNs = System.nanoTime() - t0;
        continueScan();
        return true;
    }

    /**
     * One slice: at most 1.5% of the measured frame interval (at least 20 us and 256 nodes), so no frame carries a
     * whole scan; the cones of the scan's start hold for its few frames (the horizon covers them).
     */
    private static void continueScan() {
        long t0 = System.nanoTime();
        double interval = ee.vance.antimatter.frame.FrameTimeline.interval();
        long budget = interval > 0 ? Math.max(20_000L, (long) (interval * 0.015)) : 250_000L;
        Object[] nodes = sliceNodes;
        int i = sliceAt;
        int n = nodes.length;
        int done = 0;
        while (i < n) {
            Object node = nodes[i++];
            if (node != null) {
                RenderSection s = GraphNodes.section(node);
                if (s != null && WAKE.isVisible(s.getBoundingBox())) {
                    WAKE_LIST.add(s);
                }
            }
            if ((++done & 255) == 0 && System.nanoTime() - t0 > budget) {
                break;
            }
        }
        sliceAt = i;
        sliceSpentNs += System.nanoTime() - t0;
        if (i < n) {
            return;
        }
        sliceNodes = null;
        sliceGraph = null;
        long t1 = System.nanoTime();
        long now = nowMs;
        int f = visMark;
        TO_BUILD.clear();
        Object[] el = WAKE_LIST.elements();
        for (int k = 0, m = WAKE_LIST.size(); k < m; k++) {
            RenderSection s = (RenderSection) el[k];
            OledSection os = (OledSection) s;
            os.antimatter$oledSeen(now);
            if (s.isDirty() && os.antimatter$oledVisible() != f) {
                TO_BUILD.add(s);
            }
        }
        // the table is in section order, not the graph's breadth-first order: nearest first again for the builds
        if (TO_BUILD.size() > 1) {
            TO_BUILD.sort(java.util.Comparator.comparingDouble(Oled::distSq));
        }
        STATS.scans++;
        STATS.lastWake = WAKE_LIST.size();
        STATS.lastCones = WAKE.cones;
        STATS.lastAll = WAKE.all;
        long ns = sliceSpentNs + System.nanoTime() - t1;
        STATS.scanNs += ns;
        scanMs = Math.max(30, Math.min(200, ns * 50 / 1_000_000L));
    }

    /** Builds of predicted sections, nearest first, within a render thread time budget per frame. */
    private static void schedule(ClientLevel level, SectionRenderDispatcher dispatcher, boolean fill) {
        if (TO_BUILD.isEmpty()) {
            return;
        }
        long t0 = System.nanoTime();
        // render thread time for scheduling (each build copies its chunk columns): a share of the frame, so a join or
        // a teleport at 240 Hz stays smooth while a slow frame may take more
        double share = fill ? 0.12 : 0.06;
        long budget = (long) Math.max(300_000, Math.min(fill ? 4_000_000 : 1_500_000, frameSec * 1e9 * share));
        // Without build order, vanilla's queues hand out first meshes in arrival order: ahead-of-view builds would go
        // before the builds in view vanilla schedules right after. Then they only use idle builders: nothing while the
        // queue holds anything, at most one per builder thread per frame.
        boolean ordered = Feature.BUILD_ORDER.on();
        if (!ordered && dispatcher.getToBatchCount() > 0) {
            TO_BUILD.clear();
            return;
        }
        int cap = ordered ? Integer.MAX_VALUE : Math.max(1, Machine.THREADS - 2);
        var light = level.getLightEngine();
        RenderRegionCache cache = new RenderRegionCache();
        int f = visMark;
        int done = 0;
        for (int i = 0; i < TO_BUILD.size(); i++) {
            RenderSection s = TO_BUILD.get(i);
            if (!s.isDirty() || ((OledSection) s).antimatter$oledVisible() == f) {
                continue;
            }
            if (!light.lightOnInSection(SectionPos.of(s.getOrigin()))) {
                continue;
            }
            s.rebuildSectionAsync(dispatcher, cache);
            s.setNotDirty();
            done++;
            if (fill) {
                STATS.fillBuilds++;
            } else {
                STATS.wakeBuilds++;
            }
            if (done >= cap || (done & 7) == 0 && System.nanoTime() - t0 > budget) {
                break;
            }
        }
        TO_BUILD.clear();
        STATS.scheduleNs += System.nanoTime() - t0;
    }

    // ------------------------------------------------------------------ the predicted view

    /**
     * The predicted view as a frustum stand-in for vanilla's graph walk ({@code addSectionsInFrustum} asks it about
     * every section box of the graph). Cones (apex, axis, half-angle) along the predicted turn; a section is in when
     * its bounding sphere reaches into any of them, or it is near the camera.
     */
    static final class WakeTest extends Frustum {
        private static final int MAX = 32;
        private static final double STEP = Math.toRadians(15);
        private static final double R = 8 * Math.sqrt(3); // section bounding sphere
        final double[] ax = new double[MAX];
        final double[] ay = new double[MAX];
        final double[] az = new double[MAX];
        final double[] ux = new double[MAX];
        final double[] uy = new double[MAX];
        final double[] uz = new double[MAX];
        final double[] cosA = new double[MAX];
        final double[] sinA = new double[MAX];
        final double[] half = new double[MAX];
        final double[] bx = new double[MAX];
        final double[] by = new double[MAX];
        final double[] bz = new double[MAX];
        final double[] cos2 = new double[MAX];
        final boolean[] wide = new boolean[MAX];
        int cones;
        boolean all;
        double nearSq;

        WakeTest() {
            super(new Matrix4f(), new Matrix4f());
        }

        /** {@code optionFov}: the player's field of view setting in degrees. */
        void setup(boolean fill, double optionFov) {
            cones = 0;
            all = fill;
            double near = 32;
            nearSq = sq(near + R);
            if (fill) {
                return;
            }
            double t = horizon();
            // the widest field of view reachable soon: the option with sprint (zoom released), plus what it is widening by
            double optFov = optionFov * 1.15;
            double fov = Math.max(Math.max(fovY, fovRecent), optFov) + Math.max(0, fovRate) * t;
            fov = Math.min(fov, 179);
            double tanY = Math.tan(Math.toRadians(fov) / 2);
            double halfDiag = Math.atan(tanY * Math.sqrt(1 + aspect * aspect));
            double margin = Math.toRadians(Config.oledMarginDeg) + 0.25 * Math.toRadians(turnPeak) * t;
            double arcYaw = yawRate * t;
            double arcPitch = pitchRate * t;
            double arc = Math.toRadians(Math.hypot(arcYaw, arcPitch));
            if (arc + halfDiag + margin >= Math.PI) {
                all = true;
                return;
            }
            int k = Math.max(1, (int) Math.ceil(arc / STEP));
            double extra = k > 1 ? STEP / 2 : 0;
            // first person: the F5 back view sees from up to `zoom` blocks behind; the apex moves back by that much
            double back = (cameraType == CameraType.FIRST_PERSON ? zoom : 0) + 1;
            double vx = velX;
            double vy = velY;
            double vz = velZ;
            double vlen = Math.sqrt(vx * vx + vy * vy + vz * vz);
            if (vlen * t > 64) {
                double sc = 64 / (vlen * t);
                vx *= sc;
                vy *= sc;
                vz *= sc;
            }
            for (int i = 0; i <= k && cones < MAX - 1; i++) {
                double fr = k == 0 ? 0 : (double) i / k;
                double yw = Math.toRadians(yaw + arcYaw * fr);
                double pt = Math.toRadians(Math.max(-90, Math.min(90, pitch + arcPitch * fr)));
                double dx = -Math.sin(yw) * Math.cos(pt);
                double dy = -Math.sin(pt);
                double dz = Math.cos(yw) * Math.cos(pt);
                double tt = t * fr;
                add(camX + vx * tt - dx * back, camY + vy * tt - dy * back, camZ + vz * tt - dz * back, dx, dy, dz,
                        halfDiag + margin + extra);
            }
            if (cameraType != CameraType.FIRST_PERSON) {
                // the next F5 view looks the other way: front view from `zoom` ahead of the eye, or first person
                double h = halfDiag + Math.toRadians(Config.oledMarginDeg);
                if (cameraType == CameraType.THIRD_PERSON_BACK) {
                    add(eyeX + lookX * (zoom + 1), eyeY + lookY * (zoom + 1), eyeZ + lookZ * (zoom + 1), -lookX, -lookY, -lookZ, h);
                } else {
                    add(eyeX - lookX, eyeY - lookY, eyeZ - lookZ, lookX, lookY, lookZ, h);
                }
            }
        }

        private void add(double x, double y, double z, double dx, double dy, double dz, double h) {
            int i = cones++;
            ax[i] = x;
            ay[i] = y;
            az[i] = z;
            double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
            ux[i] = dx / l;
            uy[i] = dy / l;
            uz[i] = dz / l;
            half[i] = h;
            cosA[i] = Math.cos(h);
            sinA[i] = Math.sin(h);
            // below 90 degrees: every point within R of the cone lies in the same cone with its apex moved back by
            // R / sin(half) (its sides are R away), so a section's bounding sphere is tested with its center alone
            wide[i] = h >= Math.PI / 2 - 1e-3;
            double back = wide[i] ? 0 : R / sinA[i];
            bx[i] = x - ux[i] * back;
            by[i] = y - uy[i] * back;
            bz[i] = z - uz[i] * back;
            cos2[i] = cosA[i] * cosA[i];
        }

        @Override
        public boolean isVisible(AABB box) {
            if (all) {
                return true;
            }
            double cx = (box.minX + box.maxX) * 0.5;
            double cy = (box.minY + box.maxY) * 0.5;
            double cz = (box.minZ + box.maxZ) * 0.5;
            if (sq(cx - camX) + sq(cy - camY) + sq(cz - camZ) <= nearSq) {
                return true;
            }
            for (int i = 0; i < cones; i++) {
                if (!wide[i]) {
                    double wx = cx - bx[i];
                    double wy = cy - by[i];
                    double wz = cz - bz[i];
                    double t = wx * ux[i] + wy * uy[i] + wz * uz[i];
                    if (t > 0 && t * t >= (wx * wx + wy * wy + wz * wz) * cos2[i]) {
                        return true;
                    }
                    continue;
                }
                double wx = cx - ax[i];
                double wy = cy - ay[i];
                double wz = cz - az[i];
                double d2 = wx * wx + wy * wy + wz * wz;
                if (d2 <= R * R) {
                    return true;
                }
                double d = Math.sqrt(d2);
                double sinB = R / d;
                if (half[i] + Math.asin(sinB) >= Math.PI) {
                    return true;
                }
                double cosB = Math.sqrt(1 - sinB * sinB);
                // angle(w, u) <= half + beta  <=>  cos(angle) >= cos(half + beta)
                double cosLimit = cosA[i] * cosB - sinA[i] * sinB;
                if ((wx * ux[i] + wy * uy[i] + wz * uz[i]) >= cosLimit * d) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Where the view will be half a horizon from now while turning: one cone (immutable, read by the build queue on
     * its own thread). Null when the camera is not turning.
     */
    static final class Soon extends Frustum {
        private final double ax;
        private final double ay;
        private final double az;
        private final double ux;
        private final double uy;
        private final double uz;
        private final double half;

        private Soon(double ax, double ay, double az, double ux, double uy, double uz, double half) {
            super(new Matrix4f(), new Matrix4f());
            this.ax = ax;
            this.ay = ay;
            this.az = az;
            this.ux = ux;
            this.uy = uy;
            this.uz = uz;
            this.half = half;
        }

        static Soon of() {
            if (Math.hypot(yawRate, pitchRate) < 20) {
                return null;
            }
            double t = horizon() * 0.5;
            double yw = Math.toRadians(yaw + yawRate * t);
            double pt = Math.toRadians(Math.max(-90, Math.min(90, pitch + pitchRate * t)));
            double dx = -Math.sin(yw) * Math.cos(pt);
            double dy = -Math.sin(pt);
            double dz = Math.cos(yw) * Math.cos(pt);
            double tanY = Math.tan(Math.toRadians(Math.min(179, fovY)) / 2);
            double h = Math.atan(tanY * Math.sqrt(1 + aspect * aspect)) + Math.toRadians(Config.oledMarginDeg);
            return new Soon(camX, camY, camZ, dx, dy, dz, h);
        }

        @Override
        public boolean isVisible(AABB box) {
            double wx = (box.minX + box.maxX) * 0.5 - ax;
            double wy = (box.minY + box.maxY) * 0.5 - ay;
            double wz = (box.minZ + box.maxZ) * 0.5 - az;
            double d = Math.sqrt(wx * wx + wy * wy + wz * wz);
            double r = 8 * Math.sqrt(3);
            if (d <= r) {
                return true;
            }
            double a = Math.acos(Math.max(-1, Math.min(1, (wx * ux + wy * uy + wz * uz) / d)));
            return a <= half + Math.asin(r / d);
        }
    }

    // ------------------------------------------------------------------ sleep: give mesh memory back

    /** Sections this close to the camera never sleep (a turn shows them at once, and they are few). */
    private static final double KEEP_NEAR = 48;
    /** Sections out of the predicted view at least this long may go while over budget. */
    private static final long MIN_IDLE_MS = 5_000L;
    private static final int SWEEP_PER_FRAME = 2048;
    private static long storeBytes;
    private static final int EVICT_PER_FRAME = 128;

    /** Mesh memory kept at most: the config, or a quarter of video memory, or system memory / 16. */
    public static long budgetBytes() {
        if (Config.oledBudgetMB > 0) {
            return (long) Config.oledBudgetMB << 20;
        }
        // Integrated graphics report only the firmware carve-out (512 MiB on a Ryzen APU) while meshes live in shared RAM.
        long fromVram = Machine.vramKb > 0 && Machine.gpuKind == ee.vance.antimatter.early.HardwareDefaults.GpuKind.DISCRETE
                ? Machine.vramKb * 1024L / 4 : Long.MAX_VALUE;
        long fromRam = Machine.TOTAL_RAM > 0 ? Machine.TOTAL_RAM / 16 : 1L << 30;
        long b = Math.min(fromVram, fromRam);
        return Math.max(96L << 20, Math.min(8L << 30, b));
    }

    /** A slice of all sections per frame: what is resident, and which resident sections may sleep. */
    private static void sweep(ViewArea area, boolean on) {
        long t0 = System.nanoTime();
        RenderSection[] all = area.sections;
        int n = all.length;
        if (sweepAt >= n) {
            // a full pass ended: decide what sleeps (oldest first)
            residentBytes = sweepBytes;
            residentCpuBytes = sweepCpuBytes;
            residentSections = sweepResident;
            residentUnseenBytes = sweepUnseenBytes;
            sweepUnseenBytes = 0;
            if (on) {
                decide();
            }
            sweepAt = 0;
            sweepBytes = 0;
            sweepCpuBytes = 0;
            sweepResident = 0;
            CANDIDATES.clear();
        }
        int end = Math.min(n, sweepAt + SWEEP_PER_FRAME);
        long now = nowMs;
        double keep = sq(KEEP_NEAR);
        for (int i = sweepAt; i < end; i++) {
            RenderSection s = all[i];
            SectionData d = ((TerrainSection) s).antimatter$terrain();
            if (d == null || d.region == null) {
                continue;
            }
            long b = Terrain.sectionBytes(d);
            sweepBytes += b;
            sweepCpuBytes += Terrain.sectionCpuBytes(d) + cpuSortBytes(s);
            sweepResident++;
            OledSection os = (OledSection) s;
            if (now - os.antimatter$oledSeen() >= 1000) {
                sweepUnseenBytes += b;
            }
            if (on && now - os.antimatter$oledSeen() >= MIN_IDLE_MS && distSq(s) >= keep) {
                CANDIDATES.add(s);
            }
        }
        sweepAt = end;
        STATS.sweepNs += System.nanoTime() - t0;
    }

    /** Vanilla's translucent sort state (one centroid per quad) kept on the compiled section, estimated in bytes. */
    private static long cpuSortBytes(RenderSection s) {
        var c = s.getCompiled();
        if (c instanceof CompiledSectionAccessHolder h) {
            return h.antimatter$sortBytes();
        }
        return 0;
    }

    private static void decide() {
        EVICT.clear();
        evictAt = 0;
        if (CANDIDATES.isEmpty()) {
            return;
        }
        long now = nowMs;
        long idle = Config.oledIdleSeconds * 1000L;
        long over = residentBytes - budgetBytes();
        if (idle <= 0 && over <= 0) {
            return;
        }
        // Sections the cave graph does not reach cannot come into view by turning, only by moving (and the graph
        // grows back toward them first): they sleep after the idle time. Sections in the graph can be one flick away,
        // and rebuilding half the world faster than a 180 degree turn is beyond any machine at high render
        // distances (measured: section 3), so they sleep only while the meshes exceed the budget.
        int pass = markGraph();
        ArrayList<RenderSection> rest = new ArrayList<>(CANDIDATES.size());
        for (RenderSection s : CANDIDATES) {
            OledSection os = (OledSection) s;
            if (idle > 0 && os.antimatter$oledGraph() != pass && now - os.antimatter$oledSeen() >= idle) {
                EVICT.add(s);
                over -= Terrain.sectionBytes(((TerrainSection) s).antimatter$terrain());
            } else {
                rest.add(s);
            }
        }
        if (over <= 0 || rest.isEmpty()) {
            return;
        }
        // over budget: out of the graph first, then the least recently seen, then the farthest
        rest.sort((a, b) -> {
            boolean ga = ((OledSection) a).antimatter$oledGraph() == pass;
            boolean gb = ((OledSection) b).antimatter$oledGraph() == pass;
            if (ga != gb) {
                return ga ? 1 : -1;
            }
            long sa = ((OledSection) a).antimatter$oledSeen() / 1000;
            long sb = ((OledSection) b).antimatter$oledSeen() / 1000;
            if (sa != sb) {
                return Long.compare(sa, sb);
            }
            return Double.compare(distSq(b), distSq(a));
        });
        for (RenderSection s : rest) {
            if (over <= 0) {
                break;
            }
            EVICT.add(s);
            over -= Terrain.sectionBytes(((TerrainSection) s).antimatter$terrain());
        }
    }

    private static SectionOcclusionGraph lastGraph;
    private static final ObjectArrayList<RenderSection> GRAPH_LIST = new ObjectArrayList<>(8192);
    private static final Frustum EVERYTHING = new Frustum(new Matrix4f(), new Matrix4f()) {
        @Override
        public boolean isVisible(AABB box) {
            return true;
        }
    };
    private static int graphPass;

    /**
     * Stamps every section of the current graph and returns the stamp. Sections out of the graph cannot come into
     * view by turning.
     */
    private static int markGraph() {
        int pass = ++graphPass;
        if (lastGraph == null) {
            return pass;
        }
        GRAPH_LIST.clear();
        lastGraph.addSectionsInFrustum(EVERYTHING, GRAPH_LIST);
        Object[] el = GRAPH_LIST.elements();
        for (int i = 0, n = GRAPH_LIST.size(); i < n; i++) {
            ((OledSection) el[i]).antimatter$oledGraph(pass);
        }
        GRAPH_LIST.clear();
        return pass;
    }

    private static void evictSome() {
        int n = 0;
        long now = nowMs;
        while (evictAt < EVICT.size() && n < EVICT_PER_FRAME) {
            RenderSection s = EVICT.get(evictAt++);
            OledSection os = (OledSection) s;
            // checked again: it may have come back into the predicted view since the sweep
            if (now - os.antimatter$oledSeen() < MIN_IDLE_MS || os.antimatter$oledVisible() == visMark) {
                continue;
            }
            if (evict(s)) {
                n++;
            }
        }
    }

    /**
     * The section gives its mesh memory back: live tasks cancelled (their uploads are dropped by generation), store
     * ranges and CPU copies freed, the compile result replaced by one that keeps its visibility through faces (the
     * graph is unchanged) and block entity list but has no layers and no sort state, and the section marked dirty so
     * it builds again when it wakes.
     */
    static boolean evict(RenderSection s) {
        var c = s.getCompiled();
        if (c == SectionRenderDispatcher.CompiledSection.UNCOMPILED || c == SectionRenderDispatcher.CompiledSection.EMPTY
                || c.hasNoRenderableLayers()) {
            return false;
        }
        OledSection os = (OledSection) s;
        os.antimatter$oledCancel();
        os.antimatter$oledEvicted(true); // new generation: uploads of builds made before now are dropped
        long b = Terrain.evict(s);
        if (c instanceof CompiledSectionAccessHolder h) {
            s.compiled.set(h.antimatter$sleeping());
            ee.vance.antimatter.animtex.AnimTex.published();
            if (s instanceof ee.vance.antimatter.frame.SectionLists.Flags f) {
                f.antimatter$meshPublished(); // render.sectionLists: the block entity flag follows the published mesh
            }
        }
        s.setDirty(false);
        STATS.evictions++;
        STATS.evictedBytes += b;
        return true;
    }

    /** Implemented on vanilla's CompiledSection by the oled mixin group. */
    public interface CompiledSectionAccessHolder {
        /** A copy with the same visibility and block entities, no layers, no sort state. */
        SectionRenderDispatcher.CompiledSection antimatter$sleeping();

        long antimatter$sortBytes();
    }

    // ------------------------------------------------------------------ holes in view (pop-in)

    /**
     * Render thread, compileSections RETURN (this frame's uploads have landed): sections in the frustum and the
     * visible list without a mesh. Evicted ones are this feature's holes; never built ones (a chunk section with
     * blocks) are holes vanilla has too.
     */
    public static void count(ObjectArrayList<RenderSection> visible, ClientLevel level) {
        Frustum f = view;
        // Statistics only (the holes lines of /antimatter oled): no walk while nobody looks.
        if (f == null || level == null || !ee.vance.antimatter.probe.Watch.on()) {
            return;
        }
        long t0 = System.nanoTime();
        try {
            int ev = 0;
            int nw = 0;
            Object[] el = visible.elements();
            for (int i = 0, n = visible.size(); i < n; i++) {
                RenderSection s = (RenderSection) el[i];
                if (((OledSection) s).antimatter$oledEvicted()) {
                    if (f.isVisible(s.getBoundingBox())) {
                        ev++;
                    }
                } else if (s.getCompiled() == SectionRenderDispatcher.CompiledSection.UNCOMPILED && hasBlocks(level, s.getOrigin())
                        && f.isVisible(s.getBoundingBox())) {
                    nw++;
                }
            }
            STATS.frameInView = visible.size();
            if (ev > 0) {
                STATS.holeFramesEvicted++;
                STATS.holeSectionsEvicted += ev;
            }
            if (nw > 0) {
                STATS.holeFramesNew++;
                STATS.holeSectionsNew += nw;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_OLED, t);
        }
        STATS.countNs += System.nanoTime() - t0;
    }

    private static boolean hasBlocks(ClientLevel level, BlockPos origin) {
        LevelChunk c = level.getChunkSource().getChunk(origin.getX() >> 4, origin.getZ() >> 4, false);
        if (c == null) {
            return false;
        }
        int idx = level.getSectionIndex(origin.getY());
        LevelChunkSection[] secs = c.getSections();
        return idx >= 0 && idx < secs.length && !secs[idx].hasOnlyAir();
    }

    // ------------------------------------------------------------------ display

    public static long residentBytes() {
        return storeBytes;
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        Stats s = STATS;
        double fr = Math.max(1, s.frames);
        out.add(String.format(Locale.ROOT, "OLED world: %s%s, budget %.0f MB, idle %d s, horizon %.0f ms (build latency %.0f ms), turn %.0f deg/s, fill %s",
                on() ? "on" : "off", Guard.failed(Feature.TERRAIN_OLED) ? " (failed)" : "", budgetBytes() / 1048576.0, Config.oledIdleSeconds,
                horizon() * 1000, latency * 1000, turnPeak, filling() ? "yes (" + fillWhy + ")" : "no"));
        out.add(String.format(Locale.ROOT, "  resident %d sections, %.1f MB store (%.1f MB out of view 1 s+) + %.1f MB CPU copies; wake set %d sections (%d cones%s)",
                residentSections, residentBytes() / 1048576.0, residentUnseenBytes / 1048576.0, residentCpuBytes / 1048576.0, s.lastWake,
                s.lastCones, s.lastAll ? ", all" : ""));
        out.add(String.format(Locale.ROOT, "  build tasks %d, %d of them for sections not in the frame's visible list",
                s.tasks, s.tasksOutOfView));
        out.add(String.format(Locale.ROOT, "  builds %d (ahead of view %d, fill %d), evicted %d (%.1f MB), woke again %d, stale uploads dropped %d",
                s.builds, s.wakeBuilds, s.fillBuilds, s.evictions, s.evictedBytes / 1048576.0, s.rewakes, Terrain.STATS.oledStale));
        out.add(String.format(Locale.ROOT, "  holes in view: evicted %d frames (%d section frames), never built %d frames (%d) of %d frames",
                s.holeFramesEvicted, s.holeSectionsEvicted, s.holeFramesNew, s.holeSectionsNew, s.frames));
        out.add(String.format(Locale.ROOT, "  render thread per frame: scan %.3f ms (%d scans, %d answered from the last), schedule %.3f ms, sweep %.3f ms, count %.3f ms",
                s.scanNs / 1e6 / fr, s.scans, s.rewalks, s.scheduleNs / 1e6 / fr, s.sweepNs / 1e6 / fr, s.countNs / 1e6 / fr));
        return out;
    }

    /** Tests: the camera state the predicted view is built from (no game running). */
    static void testCamera(double x, double y, double z, float yawDeg, float pitchDeg, double fovYDeg, double aspectRatio,
                           double yawDegPerSec, double pitchDegPerSec, CameraType type) {
        camX = x;
        camY = y;
        camZ = z;
        yaw = yawDeg;
        pitch = pitchDeg;
        fovY = fovYDeg;
        aspect = aspectRatio;
        yawRate = yawDegPerSec;
        pitchRate = pitchDegPerSec;
        turnPeak = Math.hypot(yawDegPerSec, pitchDegPerSec);
        velX = velY = velZ = fovRate = 0;
        cameraType = type;
        eyeX = x;
        eyeY = y;
        eyeZ = z;
        double yr = Math.toRadians(yawDeg);
        double pr = Math.toRadians(pitchDeg);
        lookX = -Math.sin(yr) * Math.cos(pr);
        lookY = -Math.sin(pr);
        lookZ = Math.cos(yr) * Math.cos(pr);
    }

    // ------------------------------------------------------------------ helpers

    private static double distSq(RenderSection s) {
        BlockPos o = s.getOrigin();
        return sq(o.getX() + 8 - camX) + sq(o.getY() + 8 - camY) + sq(o.getZ() + 8 - camZ);
    }

    private static double sq(double v) {
        return v * v;
    }

    private static double wrap(double deg) {
        deg %= 360;
        if (deg > 180) {
            deg -= 360;
        } else if (deg < -180) {
            deg += 360;
        }
        return deg;
    }
}
