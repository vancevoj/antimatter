package ee.vance.antimatter.model;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import ee.vance.antimatter.mixin.model.ModelPartAccess;
import ee.vance.antimatter.mixin.model.PoseAccess;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.ARGB;
import org.joml.Matrix3f;
import org.joml.Matrix3fc;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.function.Consumer;

/**
 * Fast entity model path ({@code render.modelFast}).
 *
 * <p>Vanilla's {@code ModelPart.render} pushes a new pose (two fresh matrices) per part, allocates a quaternion per
 * rotated part, and {@code Cube.compile} transforms every one of a cube's 24 vertices and writes each through the
 * generic per-vertex call. Here the part tree is walked with a private matrix stack, each cube's corners (8 for a
 * standard cube, see {@link Box}) are transformed once, and when the consumer is vanilla's own {@link BufferBuilder} in
 * the standard entity format the vertices are written straight into its memory with one reservation per part.
 *
 * <p>Exactness by construction: every matrix and vector operation is the same JOML call on the same inputs in the
 * same order as vanilla (the pose copy, translate, {@code rotationZYX}, the pose stack's scale rule, {@code
 * transformPosition}, the normal transform and renormalisation, the byte packing of {@code BufferBuilder}), so every
 * written value is bit for bit vanilla's. Only the padding byte after the normal (never read) is written as zero
 * instead of left as is. A startup self-test compares both write paths with vanilla's own compile on a mirrored,
 * grown, scaled test cube and turns the feature off on any difference.
 */
public final class FastModel {
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    static final int STRIDE = 36; // DefaultVertexFormat.NEW_ENTITY

    private static volatile int state; // 0 unchecked, 1 ready, -1 off
    /**
     * Another mod hooks ModelPart.render or translateAndRotate (3D skin layers, entity model and texture features): vanilla
     * walks the part tree with those hooks, and only each part's cube compile takes the fast path.
     */
    private static volatile boolean partsOnly;
    /** Another mod can replace a cube's polygons after construction (a mutable accessor): kept cube data is checked first. */
    private static volatile boolean recheckCubes;
    private static Thread renderThread;
    private static final Ctx RENDER_CTX = new Ctx();
    private static final ThreadLocal<Ctx> OTHER_CTX = ThreadLocal.withInitial(Ctx::new);

    // stats (render thread, racy reads are fine)
    public static long roots;
    public static long cubesDirect;
    public static long facesAway;
    public static long cubesGeneric;
    public static long cubesOwn;
    public static long declined;
    public static long parts;

    private FastModel() {
    }

    /** Per-thread walk state: matrix stack, corner scratch, root call arguments. */
    static final class Ctx {
        Matrix4f[] pose = new Matrix4f[0];
        Matrix3f[] normal = new Matrix3f[0];
        boolean[] trusted = new boolean[0];
        Walker[] walkers = new Walker[0];
        float[] corners = new float[3 * 32];
        final Vector3f tmp = new Vector3f();
        final Quaternionf q = new Quaternionf();
        PoseStack scratchStack;
        boolean busy;
        int emitted;
        VertexConsumer vc;
        BufferBuilderModelAccess direct;
        int light;
        int overlay;
        int color;
        int abgr;
        /** Set while a model is written onto a sprite of a shared texture. */
        Sprites sprite;
        final Sprites sprites = Sprites.make();
        final long[] box = new long[16];
        final int[] normals = new int[6];
        /** The camera, while the caller says that it looks from the origin at a material without back sides. */
        final Eye eye = new Eye();
        boolean looking;
        /** Counted here and handed over now and then: one shared number would have all cores wait for each other. */
        int nRoots, nParts, nDirect, nGeneric, nOwn, nAway;
        int[] seen = new int[16];

        void ensure(int depth) {
            if (depth < pose.length) {
                return;
            }
            int n = Math.max(depth + 1, pose.length * 2 + 4);
            Matrix4f[] p = java.util.Arrays.copyOf(pose, n);
            Matrix3f[] m = java.util.Arrays.copyOf(normal, n);
            Walker[] w = java.util.Arrays.copyOf(walkers, n);
            for (int i = pose.length; i < n; i++) {
                p[i] = new Matrix4f();
                m[i] = new Matrix3f();
                w[i] = new Walker(this, i);
            }
            pose = p;
            normal = m;
            walkers = w;
            trusted = java.util.Arrays.copyOf(trusted, n);
        }

        float[] corners(int n) {
            if (corners.length < n * 3) {
                corners = new float[n * 3];
            }
            return corners;
        }
    }

    /** Child visitor for one depth: {@code values().forEach} walks the same order as vanilla's for-each, without an iterator. */
    static final class Walker implements Consumer<ModelPart> {
        final Ctx c;
        final int depth;

        Walker(Ctx c, int depth) {
            this.c = c;
            this.depth = depth;
        }

        @Override
        public void accept(ModelPart child) {
            walk(c, child, c.pose[depth], c.normal[depth], c.trusted[depth], depth + 1);
        }
    }

    /**
     * Renders {@code part} and its children like {@code ModelPart.render}. Returns false when vanilla should render
     * instead (nothing was written then).
     */
    public static boolean render(ModelPart part, PoseStack stack, VertexConsumer vc, int light, int overlay, int color) {
        if (state <= 0 && !ready() || partsOnly) {
            return false;
        }
        if (stack.getClass() != PoseStack.class) {
            declined++;
            return false; // a subclass may change how the stack transforms
        }
        Thread t = Thread.currentThread();
        if (renderThread == null && com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
            renderThread = t;
        }
        Ctx c = t == renderThread ? RENDER_CTX : OTHER_CTX.get();
        if (c.busy) {
            declined++;
            return false; // re-entered from foreign code inside a walk
        }
        return renderNow(c, part, stack, vc, light, overlay, color);
    }

    /**
     * What this thread draws until the next call is seen from the origin of its poses, in a material that has no back
     * sides: faces that look away may be left out.
     */
    public static void looking(boolean on) {
        (Thread.currentThread() == renderThread ? RENDER_CTX : OTHER_CTX.get()).looking = on;
    }

    /**
     * {@code ModelPart.compile} (vanilla's walk, or another mod calling it): this part's cubes through the fast path with
     * the given pose, the same calls in the same order. Returns false when vanilla should compile instead.
     */
    public static boolean compile(ModelPart part, PoseStack.Pose pose, VertexConsumer vc, int light, int overlay, int color) {
        if (state <= 0 && !ready()) {
            return false;
        }
        Thread t = Thread.currentThread();
        if (renderThread == null && com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
            renderThread = t;
        }
        Ctx c = t == renderThread ? RENDER_CTX : OTHER_CTX.get();
        if (c.busy) {
            declined++;
            return false;
        }
        c.busy = true;
        c.emitted = 0;
        try {
            setup(c, vc, light, overlay, color);
            List<ModelPart.Cube> cubes = ((ModelPartAccess) (Object) part).antimatter$cubes();
            Matrix4f m = pose.pose();
            Matrix3f n = pose.normal();
            boolean trusted = ((PoseAccess) (Object) pose).antimatter$trusted();
            cubes(c, cubes, m, n, trusted);
            c.nParts++;
            if ((c.nParts & 255) == 0) flush(c);
            return true;
        } catch (Throwable th) {
            Guard.fail(Feature.MODEL_FAST, th);
            return c.emitted > 0;
        } finally {
            c.busy = false;
            c.vc = null;
            c.direct = null;
        }
    }

    static boolean renderNow(Ctx c, ModelPart part, PoseStack stack, VertexConsumer vc, int light, int overlay, int color) {
        PoseStack.Pose top = stack.last();
        c.busy = true;
        c.emitted = 0;
        try {
            setup(c, vc, light, overlay, color);
            walk(c, part, top.pose(), top.normal(), ((PoseAccess) (Object) top).antimatter$trusted(), 0);
            c.nRoots++;
            if ((c.nRoots & 255) == 0) flush(c);
            return true;
        } catch (Throwable th) {
            Guard.fail(Feature.MODEL_FAST, th);
            // nothing written yet: vanilla renders this model; else this model's frame is incomplete once
            return c.emitted > 0;
        } finally {
            c.busy = false;
            c.vc = null;
            c.direct = null;
        }
    }

    static synchronized void flush(Ctx c) {
        roots += c.nRoots;
        parts += c.nParts;
        cubesDirect += c.nDirect;
        cubesGeneric += c.nGeneric;
        cubesOwn += c.nOwn;
        facesAway += c.nAway;
        c.nRoots = c.nParts = c.nDirect = c.nGeneric = c.nOwn = c.nAway = 0;
    }

    private static void setup(Ctx c, VertexConsumer vc, int light, int overlay, int color) {
        c.vc = vc;
        c.light = light;
        c.overlay = overlay;
        c.color = color;
        c.abgr = ARGB.toABGR(color);
        c.sprite = null;
        VertexConsumer to = vc;
        if (c.sprites != null && vc.getClass() != BufferBuilder.class) {
            VertexConsumer behind = c.sprites.unwrap(vc);
            if (behind != null) {
                to = behind;
                c.sprite = c.sprites;
            }
        }
        c.direct = direct(to);
    }

    /** The game's own buffer in the entity format, whose memory may be written straight away. Null for anything else. */
    private static BufferBuilderModelAccess direct(VertexConsumer to) {
        if (!LITTLE_ENDIAN || to.getClass() != BufferBuilder.class) return null;
        BufferBuilderModelAccess a = (BufferBuilderModelAccess) to;
        return a.antimatter$mFormat() == DefaultVertexFormat.ENTITY && a.antimatter$mMode() == PrimitiveTopology.QUADS ? a : null;
    }

    /**
     * Room for the corners of whole faces, which the caller then writes in the layout of {@link #writeDirect}. 0: they
     * have to go in one by one, because it is another consumer or another format.
     */
    public static long room(VertexConsumer to, int vertices) {
        if (state <= 0 || !Feature.MODEL_FAST.on()) return 0;
        BufferBuilderModelAccess a = direct(to);
        if (a == null || !a.antimatter$mBuilding() || a.antimatter$mVertices() != 0 && a.antimatter$mElementsToFill() != 0) return 0;
        long p = a.antimatter$mBuffer().reserve(vertices * STRIDE);
        a.antimatter$mSetVertices(a.antimatter$mVertices() + vertices);
        a.antimatter$mSetVertexPointer(p + (long) (vertices - 1) * STRIDE);
        return p;
    }

    static void walk(Ctx c, ModelPart p, Matrix4fc parentPose, Matrix3fc parentNormal, boolean parentTrusted, int depth) {
        if (!p.visible) {
            return;
        }
        ModelPartAccess a = (ModelPartAccess) (Object) p;
        List<ModelPart.Cube> cubes = a.antimatter$cubes();
        Map<String, ModelPart> children = a.antimatter$children();
        if (cubes.isEmpty() && children.isEmpty()) {
            return;
        }
        c.ensure(depth);
        // pushPose: a copy of the parent pose
        Matrix4f m = c.pose[depth].set(parentPose);
        Matrix3f n = c.normal[depth].set(parentNormal);
        boolean trusted = parentTrusted;
        // translateAndRotate, the same calls PoseStack makes
        m.translate(p.x / 16.0F, p.y / 16.0F, p.z / 16.0F);
        if (p.xRot != 0.0F || p.yRot != 0.0F || p.zRot != 0.0F) {
            Quaternionf q = turn(c.q, p.zRot, p.yRot, p.xRot);
            m.rotate(q);
            n.rotate(q);
        }
        if (p.xScale != 1.0F || p.yScale != 1.0F || p.zScale != 1.0F) {
            trusted = scale(m, n, trusted, p.xScale, p.yScale, p.zScale);
        }
        c.trusted[depth] = trusted;
        if (!p.skipDraw) {
            cubes(c, cubes, m, n, trusted);
        }
        if (!children.isEmpty()) {
            children.values().forEach(c.walkers[depth]);
        }
    }

    /** {@code Quaternionf.rotationZYX}, without the sine and root of angles that are zero: most parts turn around one axis only. */
    static Quaternionf turn(Quaternionf q, float z, float y, float x) {
        float sx = 0, cx = 1, sy = 0, cy = 1, sz = 0, cz = 1;
        if (Float.floatToRawIntBits(x) != 0) {
            sx = org.joml.Math.sin(x * 0.5F);
            cx = org.joml.Math.cosFromSin(sx, x * 0.5F);
        }
        if (Float.floatToRawIntBits(y) != 0) {
            sy = org.joml.Math.sin(y * 0.5F);
            cy = org.joml.Math.cosFromSin(sy, y * 0.5F);
        }
        if (Float.floatToRawIntBits(z) != 0) {
            sz = org.joml.Math.sin(z * 0.5F);
            cz = org.joml.Math.cosFromSin(sz, z * 0.5F);
        }
        float cycz = cy * cz, sysz = sy * sz, sycz = sy * cz, cysz = cy * sz;
        q.w = cx * cycz + sx * sysz;
        q.x = sx * cycz - cx * sysz;
        q.y = cx * sycz + sx * cysz;
        q.z = cx * cysz - sx * sycz;
        return q;
    }

    /** {@code PoseStack.scale(float, float, float)} on a pose held as two matrices; returns the new trusted flag. */
    static boolean scale(Matrix4f pose, Matrix3f normal, boolean trusted, float x, float y, float z) {
        pose.scale(x, y, z);
        if (Math.abs(x) == Math.abs(y) && Math.abs(y) == Math.abs(z)) {
            if (x < 0.0F || y < 0.0F || z < 0.0F) {
                normal.scale(Math.signum(x), Math.signum(y), Math.signum(z));
            }
            return trusted;
        }
        normal.scale(1.0F / x, 1.0F / y, 1.0F / z);
        return false;
    }

    private static void cubes(Ctx c, List<ModelPart.Cube> cubes, Matrix4f m, Matrix3f n, boolean trusted) {
        if (!(cubes instanceof RandomAccess)) {
            for (ModelPart.Cube cube : cubes) {
                cube(c, cube, m, n, trusted);
            }
            return;
        }
        int s = cubes.size();
        BufferBuilderModelAccess a = c.direct;
        if (s == 0) {
            return;
        }
        if (a == null || !a.antimatter$mBuilding() || a.antimatter$mVertices() != 0 && a.antimatter$mElementsToFill() != 0) {
            for (int i = 0; i < s; i++) {
                cube(c, cubes.get(i), m, n, trusted);
            }
            return;
        }
        // ordinary boxes in a row: room for all of them at once, and one set of normals
        boolean normals = false, eye = false;
        for (int i = 0; i < s; ) {
            int faces = 0, end = i;
            for (Box b; end < s && (b = data(cubes.get(end)).box) != null; end++) {
                if (!c.looking) {
                    faces += b.faces;
                    continue;
                }
                if (!eye) {
                    c.eye.look(m);
                    eye = true;
                    if (c.seen.length < s) c.seen = new int[s];
                }
                int seen = c.seen[end] = b.seen(c.eye);
                faces += Integer.bitCount(seen);
                c.nAway += b.faces - Integer.bitCount(seen);
            }
            if (end == i) {
                cube(c, cubes.get(i++), m, n, trusted);
                continue;
            }
            if (faces == 0) {
                c.emitted++;
                i = end;
                continue;
            }
            if (!normals) {
                Box.normals(n, trusted, c.tmp, c.normals);
                normals = true;
            }
            long p = a.antimatter$mBuffer().reserve(faces * 4 * STRIDE), lit = c.overlay & 0xFFFFFFFFL | (long) c.light << 32;
            for (int k = i; k < end; k++) {
                p = data(cubes.get(k)).box.write(p, c.looking ? c.seen[k] : -1, m, c.normals, c.abgr, lit, c.sprite, c.box, c.tmp);
            }
            a.antimatter$mSetVertices(a.antimatter$mVertices() + faces * 4);
            a.antimatter$mSetVertexPointer(p - STRIDE);
            c.emitted++;
            c.nDirect += end - i;
            i = end;
        }
    }

    private static void cube(Ctx c, ModelPart.Cube cube, Matrix4f m, Matrix3f n, boolean trusted) {
        CubeData d = data(cube);
        if (d == CubeData.UNSUPPORTED) {
            // a subclass or an unusual cube: its own compile, with a pose holding the same matrices
            PoseStack s = c.scratchStack;
            if (s == null) {
                s = c.scratchStack = new PoseStack();
            }
            PoseStack.Pose sp = s.last();
            sp.pose().set(m);
            sp.normal().set(n);
            ((PoseAccess) (Object) sp).antimatter$setTrusted(trusted);
            c.emitted++;
            c.nOwn++;
            cube.compile(sp, c.vc, c.light, c.overlay, c.color);
            return;
        }
        if (d.vertices == 0) {
            return; // no faces: vanilla writes nothing either
        }
        float[] cr = c.corners(d.corners);
        corners(d, m, cr, c.tmp);
        BufferBuilderModelAccess a = c.direct;
        if (a != null && c.sprite == null && a.antimatter$mBuilding() && (a.antimatter$mVertices() == 0 || a.antimatter$mElementsToFill() == 0)) {
            int nv = d.vertices;
            long dst = a.antimatter$mBuffer().reserve(nv * STRIDE);
            writeDirect(d, cr, n, trusted, c.tmp, dst, c.abgr, c.overlay, c.light);
            a.antimatter$mSetVertices(a.antimatter$mVertices() + nv);
            a.antimatter$mSetVertexPointer(dst + (long) (nv - 1) * STRIDE);
            c.emitted++;
            c.nDirect++;
        } else {
            c.emitted++;
            c.nGeneric++;
            writeGeneric(d, cr, n, trusted, c.tmp, c.vc, c.color, c.overlay, c.light);
        }
    }

    static CubeData data(ModelPart.Cube cube) {
        if (cube.getClass() != ModelPart.Cube.class) {
            return CubeData.UNSUPPORTED;
        }
        CubeSlot slot = (CubeSlot) cube;
        Object o = slot.antimatter$data();
        if (o != null && recheckCubes && o != CubeData.UNSUPPORTED && ((CubeData) o).source != CubeData.polygons(cube)) {
            o = null; // its polygons were replaced since they were read
        }
        if (o == null) {
            try {
                o = CubeData.of(cube);
            } catch (ReflectiveOperationException e) {
                o = CubeData.UNSUPPORTED;
            }
            slot.antimatter$setData(o);
        }
        return (CubeData) o;
    }

    /** Each distinct corner through the pose once: {@code Matrix4f.transformPosition}, as vanilla does per vertex. */
    static void corners(CubeData d, Matrix4f m, float[] out, Vector3f tmp) {
        float[] p = d.pos;
        for (int i = 0, k = 0; i < d.corners; i++, k += 3) {
            m.transformPosition(p[k], p[k + 1], p[k + 2], tmp);
            out[k] = tmp.x;
            out[k + 1] = tmp.y;
            out[k + 2] = tmp.z;
        }
    }

    /** {@code PoseStack.Pose.transformNormal}: the normal matrix, renormalised unless the pose is trusted. */
    static void normal(CubeData d, int poly, Matrix3f n, boolean trusted, Vector3f tmp) {
        int k = poly * 3;
        n.transform(d.normal[k], d.normal[k + 1], d.normal[k + 2], tmp);
        if (!trusted) {
            tmp.normalize();
        }
    }

    /** Vanilla's {@code BufferBuilder.normalIntValue}. */
    static int normalByte(float f) {
        return (int) (Math.clamp(f, -1.0F, 1.0F) * 127.0F) & 0xFF;
    }

    /** The cube's vertices in the NEW_ENTITY layout at {@code dst} (little endian), as BufferBuilder's fast path writes them. */
    static void writeDirect(CubeData d, float[] cr, Matrix3f n, boolean trusted, Vector3f tmp, long dst, int abgr, int overlay, int light) {
        long p = dst;
        int[] corner = d.corner;
        float[] uv = d.uv;
        for (int q = 0; q < d.polys; q++) {
            normal(d, q, n, trusted, tmp);
            int packed = normalByte(tmp.x) | normalByte(tmp.y) << 8 | normalByte(tmp.z) << 16;
            for (int k = d.start[q], e = d.start[q + 1]; k < e; k++) {
                int ci = corner[k] * 3;
                MemoryUtil.memPutFloat(p, cr[ci]);
                MemoryUtil.memPutFloat(p + 4, cr[ci + 1]);
                MemoryUtil.memPutFloat(p + 8, cr[ci + 2]);
                MemoryUtil.memPutInt(p + 12, abgr);
                MemoryUtil.memPutFloat(p + 16, uv[k * 2]);
                MemoryUtil.memPutFloat(p + 20, uv[k * 2 + 1]);
                MemoryUtil.memPutInt(p + 24, overlay);
                MemoryUtil.memPutInt(p + 28, light);
                MemoryUtil.memPutInt(p + 32, packed);
                p += STRIDE;
            }
        }
    }

    /** Any other consumer: the same 11-argument call vanilla makes per vertex, with the shared corner results. */
    static void writeGeneric(CubeData d, float[] cr, Matrix3f n, boolean trusted, Vector3f tmp, VertexConsumer vc, int color, int overlay, int light) {
        int[] corner = d.corner;
        float[] uv = d.uv;
        for (int q = 0; q < d.polys; q++) {
            normal(d, q, n, trusted, tmp);
            float nx = tmp.x;
            float ny = tmp.y;
            float nz = tmp.z;
            for (int k = d.start[q], e = d.start[q + 1]; k < e; k++) {
                int ci = corner[k] * 3;
                vc.addVertex(cr[ci], cr[ci + 1], cr[ci + 2], color, uv[k * 2], uv[k * 2 + 1], overlay, light, nx, ny, nz);
            }
        }
    }

    // ---- readiness: foreign patches, reflection, self-test ----

    private static synchronized boolean ready() {
        if (state != 0) {
            return state > 0;
        }
        try {
            String why = check();
            if (why != null) {
                state = -1;
                Guard.disable(Feature.MODEL_FAST, why);
                return false;
            }
            // the shared context belongs to the render thread only; a first call from elsewhere uses per-thread ones
            renderThread = com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread() ? Thread.currentThread() : null;
            state = 1;
            Log.info("Fast model path on: self-test matched vanilla bit for bit");
            return true;
        } catch (Throwable t) {
            state = -1;
            Guard.fail(Feature.MODEL_FAST, t);
            return false;
        }
    }

    private static String check() {
        if (!LITTLE_ENDIAN) {
            return "big endian platform";
        }
        if (CubeData.unavailable() != null) {
            return "vanilla cube internals not readable: " + CubeData.unavailable();
        }
        // Another mod's code in what a cube's compile does: no fast path at all. In the part walk (render and its
        // transform): vanilla walks, the fast path only compiles each part's cubes, so those hooks all run.
        String mp = "net/minecraft/client/model/geom/ModelPart";
        String cube = ForeignPatches.text(ForeignPatches.hits("net/minecraft/client/model/geom/ModelPart$Cube", java.util.Set.of("compile")));
        var compiling = ForeignPatches.hits(mp, java.util.Set.of("compile"));
        // Only at the start of compile, before ours: they see every part when vanilla walks (map mods note which parts a mob's picture has).
        boolean early = ForeignPatches.oursLast && !compiling.isEmpty() && compiling.stream().allMatch(ForeignPatches.Hit::startOnly);
        String compile = early ? null : ForeignPatches.text(compiling);
        if (cube != null || compile != null) {
            return "another mod patches cube compiling (" + (cube != null ? cube : "") + (compile != null ? " " + compile : "") + ")";
        }
        String walk = ForeignPatches.text(ForeignPatches.hits(mp, java.util.Set.of("render", "translateAndRotate")));
        if (walk == null && early) walk = ForeignPatches.text(compiling);
        partsOnly = walk != null;
        java.util.List<String> mut = ForeignPatches.mutators("net/minecraft/client/model/geom/ModelPart$Cube");
        recheckCubes = !mut.isEmpty();
        String r = SelfTest.run();
        if (r == null && (partsOnly || recheckCubes)) {
            Log.info("Fast model path: " + (partsOnly ? "cube compile only, vanilla walks the parts (other mods hook it: " + walk + ")" : "")
                    + (recheckCubes ? (partsOnly ? "; " : "") + "cube data checked before use (" + String.join(" ", mut) + ")" : ""));
        }
        return r;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "fast model path %s%s: %d model renders, %d part compiles, cubes direct %d (%d faces left out because they look away), generic %d, own compile %d, declined %d",
                state > 0 ? "on" : state < 0 ? "off" : "idle", partsOnly ? " (cube compile only)" : "", roots, parts, cubesDirect, facesAway, cubesGeneric, cubesOwn, declined);
    }
}
