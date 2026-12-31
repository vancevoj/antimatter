package ee.vance.antimatter.frame;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.core.SectionWalkProof;
import ee.vance.antimatter.fx.Foreign;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The two per-frame walks over every visible section ({@code render.sectionLists}, T1). Vanilla walks the whole visible
 * list (render distance 12: about 4,700 sections) twice a frame, once in {@code compileSections} for the few that are
 * dirty and once in {@code renderLevel} for the few whose mesh holds block entities, chasing three to four objects per
 * section; with an RTX 4060 these two walks are over half of the render thread's Java time in flight.
 *
 * <p>Here each section carries two flags (dirty, and "its compiled mesh lists block entities", set where the mesh is
 * published or reset), and the visible sections with each flag are kept as two short lists in visible order. Both
 * loops then run vanilla's own body over the short list: the sections they skip are exactly those whose body would do
 * nothing (not dirty; an empty block entity list). The short lists are rebuilt in one pass over the visible list (two
 * flags read per section) only when the list or any flag changed since the last pass; standing still with nothing
 * changing, no pass at all.
 *
 * <p>Proof at run time: every 512th use the short list is
 * compared with what vanilla's walk would visit. Any difference turns the feature off. A mod that changes one
 * loop only excludes that loop. If another mod can refill or reorder the list, compare its elements by identity.
 */
public final class SectionLists {
    private static final int CHECK_EVERY = 512;
    /** Changes of any section's dirty flag, and the visible list's clears (any thread). */
    private static final AtomicInteger DIRTY_CHANGES = new AtomicInteger();
    /** Changes of any section's block entity flag (a mesh published or reset), and the visible list's clears. */
    private static final AtomicInteger BE_CHANGES = new AtomicInteger();
    private static final ObjectArrayList<RenderSection> DIRTY = new ObjectArrayList<>();
    private static ObjectArrayList<RenderSection> blockSections = new ObjectArrayList<>();
    private static volatile boolean customMesh;
    private static long dirtyList = Long.MIN_VALUE;
    private static int dirtyChanges;
    private static long beList = Long.MIN_VALUE;
    private static int beChanges;
    private static Object builtFor;
    private static int dirtyUses;
    private static int beUses;
    private static final int DIRTY_LOOP = 1;
    private static final int BE_LOOP = 2;
    private static final SectionOrder ORDER = new SectionOrder();
    private static boolean compareOrder;
    private static int ready;
    public static long passes;
    public static long reused;
    public static long walked;
    public static long kept;
    public static long verified;
    public static long mismatches;

    /** The flags on vanilla's RenderSection (seclists mixin). */
    public interface Flags {
        boolean antimatter$dirtyNow();

        boolean antimatter$hasBe();

        /** Reads the published mesh's block entity list again (after a direct write of the compiled field). */
        void antimatter$meshPublished();
    }

    private SectionLists() {
    }

    /** The visible list was cleared (setLevel, allChanged). */
    public static void changed() {
        DIRTY_CHANGES.incrementAndGet();
        BE_CHANGES.incrementAndGet();
        ORDER.clear();
    }

    /** A section's dirty flag flipped. */
    public static void dirtyChanged() {
        DIRTY_CHANGES.incrementAndGet();
    }

    /** A section's published mesh changed (its block entity flag may have). */
    public static void meshChanged() {
        BE_CHANGES.incrementAndGet();
    }

    /** An overridden mesh accessor or list may change or have side effects on every visit. */
    public static void customMesh() {
        if (!customMesh) {
            customMesh = true;
            Log.info("Section lists use the original block entity walk due to a custom mesh or list");
        }
    }

    /** {@code compileSections}: the visible list's iterator for the dirty scan. */
    public static ObjectListIterator<RenderSection> dirty(ObjectArrayList<RenderSection> visible, Operation<ObjectListIterator<RenderSection>> original) {
        if (visible.getClass() != ObjectArrayList.class || !usable(DIRTY_LOOP)) {
            return original.call(visible);
        }
        try {
            ensure(visible, true);
            if (++dirtyUses % CHECK_EVERY == 0) {
                ObjectArrayList<RenderSection> ref = new ObjectArrayList<>();
                for (RenderSection s : visible) {
                    if (s.isDirty()) {
                        ref.add(s);
                    }
                }
                if (!verify(ref, DIRTY, "dirty")) {
                    return original.call(visible);
                }
            }
            kept += visible.size() - DIRTY.size();
            return DIRTY.iterator();
        } catch (Throwable t) {
            Guard.fail(Feature.SECTION_LISTS, t);
            return original.call(visible);
        }
    }

    /** {@code renderLevel}: the visible list's iterator for the block entity loop. */
    public static ObjectListIterator<RenderSection> blockEntities(ObjectArrayList<RenderSection> visible, ObjectListIterator<RenderSection> original) {
        if (visible == null || customMesh || visible.getClass() != ObjectArrayList.class || !usable(BE_LOOP)) {
            return original;
        }
        try {
            ensure(visible, false);
            if (++beUses % CHECK_EVERY == 0) {
                ObjectArrayList<RenderSection> ref = new ObjectArrayList<>();
                for (RenderSection s : visible) {
                    if (!s.getCompiled().getRenderableBlockEntities().isEmpty()) {
                        ref.add(s);
                    }
                }
                if (!verify(ref, blockSections, "block entity")) {
                    return original;
                }
            }
            kept += visible.size() - blockSections.size();
            return blockSections.iterator();
        } catch (Throwable t) {
            Guard.fail(Feature.SECTION_LISTS, t);
            return original;
        }
    }

    private static boolean verify(ObjectArrayList<RenderSection> ref, ObjectArrayList<RenderSection> ours, String what) {
        verified++;
        boolean same = ref.size() == ours.size();
        for (int i = 0; same && i < ref.size(); i++) {
            same = ref.get(i) == ours.get(i);
        }
        if (!same) {
            mismatches++;
            Guard.disable(Feature.SECTION_LISTS, "the kept " + what + " sections differ from vanilla's walk (" + ours.size() + " against " + ref.size() + ")");
            dirtyList = Long.MIN_VALUE;
            beList = Long.MIN_VALUE;
        }
        return same;
    }

    /**
     * Brings the short list a loop is about to use up to date: when the visible list changed, one pass rebuilds both;
     * otherwise only the asked list, and only when one of its flags changed since its last pass.
     */
    private static void ensure(ObjectArrayList<RenderSection> visible, boolean dirtyLoop) {
        long list = compareOrder ? ORDER.observe(visible.elements(), visible.size()) : VisibleSections.stamp(visible);
        int dc = DIRTY_CHANGES.get();
        int bc = BE_CHANGES.get();
        boolean sameList = builtFor == visible;
        boolean needDirty = !sameList || list != dirtyList || dc != dirtyChanges;
        boolean needBe = !sameList || list != beList || bc != beChanges;
        boolean doDirty = (ready & DIRTY_LOOP) != 0 && needDirty && (dirtyLoop || list != dirtyList || !sameList);
        boolean doBe = !customMesh && (ready & BE_LOOP) != 0 && needBe && (!dirtyLoop || list != beList || !sameList);
        if (dirtyLoop ? !needDirty : !needBe) {
            reused++;
            return;
        }
        passes++;
        if (doDirty) {
            DIRTY.clear();
        }
        if (doBe) {
            // A block entity renderer can draw a second level before the first walk has finished.
            // Its new list must not mutate the iterator already in use by the outer level.
            blockSections = new ObjectArrayList<>(blockSections.size());
        }
        Object[] a = visible.elements();
        int n = visible.size();
        walked += n;
        for (int i = 0; i < n; i++) {
            RenderSection s = (RenderSection) a[i];
            if (s.getClass() != RenderSection.class) {
                throw new IllegalStateException("Custom render section: " + s.getClass().getName());
            }
            Flags f = (Flags) s;
            if (doDirty && f.antimatter$dirtyNow()) {
                DIRTY.add(s);
            }
            if (doBe && f.antimatter$hasBe()) {
                blockSections.add(s);
            }
        }
        if (doDirty) {
            dirtyList = list;
            dirtyChanges = dc;
        }
        if (doBe) {
            beList = list;
            beChanges = bc;
        }
        builtFor = visible;
    }

    private static boolean usable(int loop) {
        if (!Feature.SECTION_LISTS.on()) {
            return false;
        }
        if (ready == 0) {
            try {
                prepare();
            } catch (Throwable t) {
                Guard.fail(Feature.SECTION_LISTS, t);
                return false;
            }
        }
        return ready > 0 && (ready & loop) != 0;
    }

    private static synchronized void prepare() {
        if (ready != 0) {
            return;
        }
        String renderer = "net.minecraft.client.renderer.LevelRenderer";
        String section = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection";
        String mesh = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$CompiledSection";
        if (ForeignPatches.registered(renderer).stream().noneMatch(m -> m.getClassName().equals(
                "ee.vance.antimatter.mixin.seclists.LevelRendererListsMixin"))
                || ForeignPatches.registered(section).stream().noneMatch(m -> m.getClassName().equals(
                "ee.vance.antimatter.mixin.seclists.RenderSectionListsMixin"))) {
            ready = -1;
            Guard.disable(Feature.SECTION_LISTS, "missing hook metadata");
            return;
        }
        String common = Foreign.touchingAny(Set.of("reset", "setOrigin", "releaseBuffers"), section);
        var dirtyHooks = ForeignPatches.hits(renderer, Set.of("compileSections"));
        var beHooks = ForeignPatches.hits(renderer, Set.of("renderLevel"));
        String dirty = interior(dirtyHooks);
        if (dirty == null) {
            dirty = Foreign.touchingAny(Set.of("isDirty"), section);
        }
        // setDirty and setNotDirty have observers outside their injected bodies, including cancellation.
        // A whole-method replacement or wrapper could move a write outside our observer.
        var changes = ForeignPatches.hits(section, Set.of("setDirty", "setNotDirty"));
        if (dirty == null) {
            for (var change : changes) {
                if (!change.kind().equals("Inject")) {
                    dirty = change.toString();
                    break;
                }
            }
        }
        // renderLevel includes the sky, terrain, entities and global block entities. Only a proven vanilla
        // empty path may skip visits. An unreadable hook or whole-body replacement always opts out.
        String be = SectionWalkProof.reason();
        for (var hook : beHooks) {
            if (Set.of("unreadable", "merged", "Overwrite").contains(hook.kind())) {
                be = hook.toString();
                break;
            }
        }
        if (be == null) {
            be = Foreign.touchingAny(Set.of("setCompiled", "getCompiled"), section);
        }
        if (be == null) {
            be = Foreign.touchingAny(Set.of("getRenderableBlockEntities"), mesh);
        }
        if (common != null || (dirty != null && be != null)) {
            ready = -1;
            Guard.disable(Feature.SECTION_LISTS, "another mod changes the section loops ("
                    + (common != null ? common : dirty + ", " + be) + ")");
            return;
        }
        compareOrder = !changes.isEmpty() || !dirtyHooks.isEmpty() || !beHooks.isEmpty() || dirty != null || be != null
                || Foreign.touchingAny(Set.of("applyFrustum", "allChanged", "setLevel"), renderer) != null;
        ready = (dirty == null ? DIRTY_LOOP : 0) | (be == null ? BE_LOOP : 0);
        if (compareOrder) {
            Log.info("Section lists check visible order on each use. Dirty loop: "
                    + (dirty == null ? "short" : dirty) + ". Block entity loop: " + (be == null ? "short" : be));
        }
    }

    private static String interior(java.util.List<ForeignPatches.Hit> hits) {
        for (var h : hits) {
            if (!h.boundaryOnly() || !h.desc().endsWith("Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V")) {
                return h.mixin() + "." + h.handler() + " " + h.kind() + " at " + h.at() + " " + h.target();
            }
        }
        return null;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "section lists %s: %d passes over %d sections, %d reused, %d section visits skipped; %d checked against vanilla's walk, %d differed; visible list refills: %d with the same sections (stamp kept), %d changed",
                Feature.SECTION_LISTS.on() ? "on" : "off", passes, walked, reused, kept, verified, mismatches, VisibleSections.kept, VisibleSections.changed);
    }
}
