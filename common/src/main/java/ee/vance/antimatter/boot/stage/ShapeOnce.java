package ee.vance.antimatter.boot.stage;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.concurrent.atomic.AtomicLong;

/**
 * {@code boot.shapeOnce}: while a block state builds its cache ({@code initCache}), vanilla asks the block for the same
 * shapes with the same arguments (the empty getter, the origin, the empty collision context) again and again: the
 * support shape once per side and support type (18 times), and through it the collision shape and the shape. Inside
 * that window the support shape is asked once per state and handed out again (which also asks the collision shape and
 * the shape under it once instead of 18 times); the cache is a snapshot of those very calls, so a block whose shape
 * methods return the same shape for the same arguments gets the same cache. The shape and collision shape calls are
 * not wrapped: they run on every raycast and collision query of the game.
 */
public final class ShapeOnce {
    private static final ThreadLocal<Frame> FRAME = new ThreadLocal<>();
    private static volatile boolean timed;
    private static final ThreadLocal<SupportFaces> REBUILD = new ThreadLocal<>();
    private static volatile SupportFaces faces = new SupportFaces(8192);
    private static final AtomicLong faceHits = new AtomicLong();

    private static final class Rules {
        static final boolean STOCK = SupportFaces.compatible();
    }
    private static final AtomicLong states = new AtomicLong(), asked = new AtomicLong(), reused = new AtomicLong(), nanos = new AtomicLong();

    private static final class Frame {
        final BlockState state;
        final boolean memo;
        final java.util.function.LongSupplier clock;
        final long t0;
        final SupportFaces table;
        VoxelShape support;
        int directions;
        boolean[] tests;
        boolean hit;

        Frame(BlockState state, boolean memo, java.util.function.LongSupplier clock) {
            SupportFaces local = REBUILD.get();
            this.table = local == null ? faces : local;
            this.state = state;
            this.memo = memo;
            this.clock = clock;
            this.t0 = clock == null ? 0 : clock.getAsLong();
        }
    }

    private ShapeOnce() {
    }

    /** Opens the window; the answers are reused only with the memo on. */
    public static void begin(BlockState state) {
        boolean memo = Feature.BOOT_SHAPE_ONCE.on();
        java.util.function.LongSupplier clock = null;
        if (memo) {
            FRAME.set(new Frame(state, memo, clock));
        }
    }

    public static void end() {
        Frame f = FRAME.get();
        if (f == null) {
            return;
        }
        FRAME.remove();
        states.incrementAndGet();
        if (f.clock != null) {
            timed = true;
            nanos.addAndGet(f.clock.getAsLong() - f.t0);
        }
    }

    /**
     * Let the first direction run normally, including the block's support callback. Only the
     * remaining five directions may use the completed answers from an identical shape.
     */
    public static boolean reuseRemaining(BlockState state, boolean[] tests) {
        Frame f = FRAME.get();
        if (f == null || f.table == null || !f.memo || f.state != state) return false;
        try {
            if (++f.directions == 2 && tests.length == 18 && SupportFaces.stock(f.support) && Rules.STOCK) {
                f.tests = tests;
                if (f.table.copyRemaining(f.support, tests)) {
                    f.hit = true;
                    faceHits.incrementAndGet();
                }
            }
            return f.hit && f.tests == tests;
        } catch (Throwable t) {
            closeFaces();
            Guard.fail(Feature.BOOT_SHAPE_ONCE, t);
            return false;
        }
    }

    // Capture only the output of the loop. A mod can change the array for one state at
    // constructor return, for example when foliage becomes passable.
    public static void completed(BlockState state, boolean[] tests) {
        Frame f = FRAME.get();
        if (f == null || f.table == null || f.state != state || f.tests != tests || f.hit || f.directions != 6) return;
        try {
            f.table.save(f.support, tests);
        } catch (Throwable t) {
            closeFaces();
            Guard.fail(Feature.BOOT_SHAPE_ONCE, t);
        }
    }

    /** Tag updates can rebuild all states after startup. Never carry results across two updates. */
    public static void rebuild(Runnable original) {
        SupportFaces previous = REBUILD.get();
        try {
            REBUILD.set(new SupportFaces(8192));
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_SHAPE_ONCE, t);
        }
        try {
            original.run();
        } finally {
            if (previous == null) REBUILD.remove();
            else REBUILD.set(previous);
        }
    }

    public static void closeFaces() {
        faces = null;
    }

    private static boolean applies(Frame f, BlockState state, BlockGetter level, BlockPos pos) {
        return f != null && f.memo && f.state == state && level == EmptyBlockGetter.INSTANCE && pos == BlockPos.ZERO;
    }

    public static VoxelShape support(BlockState state, BlockGetter level, BlockPos pos, Operation<VoxelShape> original, Object block) {
        Frame f = FRAME.get();
        if (!applies(f, state, level, pos)) {
            return original.call(block, state, level, pos);
        }
        asked.incrementAndGet();
        if (f.support == null) {
            f.support = original.call(block, state, level, pos);
        } else {
            reused.incrementAndGet();
        }
        return f.support;
    }

    public static String report() {
        return String.format("Shape once: %d block state caches built%s, %d shape asks, %d answered again, %d reused face tables",
                states.get(), timed ? String.format(" in %.0f ms of thread CPU", nanos.get() / 1e6) : "", asked.get(), reused.get(), faceHits.get());
    }
}
