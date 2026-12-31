package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.fabric.Meshes;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import ee.vance.antimatter.model.FastModel;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.BlockModelFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.submit.TranslucentSubmit;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * What one core of the {@link Crowd} works with: renderers and models of its own, and a collector that turns opaque
 * models and items into vertices at once instead of only noting them down. Everything else (text, glass, flames,
 * whatever blends) is kept as a call and made again by the game thread, in the order the game would have made it.
 */
public final class Hand implements SubmitNodeCollector {
    /** The vertices of one render type, in the order they were written, and which job wrote which stretch. */
    static final class Sheet {
        final RenderType type;
        final int order;
        final boolean shadow;
        /** The material never shows the back of a face. */
        final boolean culls;
        /** Things with different programs of a shader pack ({@link Tagging}) do not share a sheet. */
        final int kind;
        boolean late;
        /** Maps and their marks: blended, never sorted, all in one layer. */
        boolean flat;
        final ByteBufferBuilder bytes = new ByteBufferBuilder(8192);
        BufferBuilder open;
        int[] runs = new int[64];
        int runCount, job = -1, from;
        /** Where its memory begins, once everything is written. */
        long address;
        long used;

        Sheet(RenderType type, int order, int kind, boolean shadow) {
            this.type = type;
            this.kind = kind;
            this.order = order;
            this.shadow = shadow;
            culls = type.nonOitPipeline.isCull();
        }

        int vertices() {
            return ((BufferBuilderModelAccess) (Object) open).antimatter$mVertices();
        }
    }

    final int index;
    final EntityRenderDispatcher entities;
    final BlockEntityRenderDispatcher blocks;
    final PoseStack poses = new PoseStack();
    /** Layers below zero exist too (ordered.length grows, LOW is the lowest). */
    private static final int LOW = -8;
    private final List<Map<RenderType, Sheet>> byOrder = new ArrayList<>();
    final List<Sheet> sheets = new ArrayList<>();
    private final List<Map<RenderType, Sheet>> late = new ArrayList<>();
    private final Map<RenderType, Sheet> flat = new IdentityHashMap<>();
    private Sheet lastSheet, shadows;
    private Sheet[] touched = new Sheet[32];
    private int touchedCount, job;
    Consumer<SubmitNodeStorage>[] calls = calls(256);
    int callCount;
    private Ordered[] ordered = new Ordered[32];
    private final QuadInstance quad = new QuadInstance();

    Hand(int index, EntityRenderDispatcher entities, BlockEntityRenderDispatcher blocks) {
        this.index = index;
        this.entities = entities;
        this.blocks = blocks;
    }

    @SuppressWarnings("unchecked")
    private static Consumer<SubmitNodeStorage>[] calls(int n) {
        return new Consumer[n];
    }

    // ---------------------------------------------------------------- one job after the other

    void begin(int job) {
        this.job = job;
        touchedCount = 0;
    }

    /** The job is done: its stretches count. */
    void keep() {
        for (int i = 0; i < touchedCount; i++) {
            Sheet s = touched[i];
            int to = s.vertices();
            if (to == s.from) continue;
            int n = s.runCount * 3;
            if (n > 0 && s.runs[n - 1] == s.from && s.runs[n - 3] / Crowd.CHUNK == job / Crowd.CHUNK) {
                s.runs[n - 1] = to; // goes on where the job before it ended
                continue;
            }
            if (n + 3 > s.runs.length) s.runs = Arrays.copyOf(s.runs, n * 2);
            s.runs[n] = job;
            s.runs[n + 1] = s.from;
            s.runs[n + 2] = to;
            s.runCount++;
        }
    }

    /** Nobody writes here any more: its memory goes back. */
    void close() {
        for (Sheet s : sheets) {
            if (s.open != null) {
                var mesh = s.open.build();
                if (mesh != null) mesh.close();
                s.open = null;
            }
            s.bytes.close();
        }
        sheets.clear();
    }

    /** The job went wrong half way: nothing it wrote counts, and the next one finds the sheets ready for a new corner. */
    void undo(int callsBefore) {
        for (int i = 0; i < touchedCount; i++) touched[i].open.elementsToFill = 0;
        touchedCount = 0;
        for (int i = callsBefore; i < callCount; i++) calls[i] = null;
        callCount = callsBefore;
    }

    /** All vertices were taken over. */
    void clear(long frame) {
        for (Sheet s : sheets) {
            if (s.open != null) {
                s.used = frame;
                var mesh = s.open.build();
                if (mesh != null) mesh.close();
                s.open = null;
            }
            s.runCount = 0;
            s.job = -1;
        }
        if ((frame & 1023) == 1023) {
            sheets.removeIf(s -> {
                if (frame - s.used < 1000) return false;
                if (s == shadows) shadows = null;
                else if (s.flat) flat.remove(s.type);
                else (s.late ? late.get(s.kind) : byOrder.get(place(s.order, s.kind))).remove(s.type);
                s.bytes.close();
                return true;
            });
            lastSheet = null;
        }
        Arrays.fill(calls, 0, callCount, null);
        callCount = 0;
    }

    private static int place(int order, int kind) {
        return (order - LOW) * Tagging.KINDS + kind;
    }

    private Sheet sheet(RenderType type, int order, int kind) {
        Sheet s = lastSheet;
        if (s == null || s.type != type || s.order != order || s.kind != kind || s.shadow) {
            int at = place(order, kind);
            while (byOrder.size() <= at) byOrder.add(new IdentityHashMap<>());
            s = byOrder.get(at).get(type);
            if (s == null) {
                byOrder.get(at).put(type, s = new Sheet(type, order, kind, false));
                sheets.add(s);
            }
            lastSheet = s;
        }
        return use(s);
    }

    private Sheet use(Sheet s) {
        if (s.open == null) s.open = new BufferBuilder(s.bytes, s.type.primitiveTopology(), s.type.format());
        if (s.job != job) {
            s.job = job;
            s.from = s.vertices();
            if (touchedCount == touched.length) touched = Arrays.copyOf(touched, touchedCount * 2);
            touched[touchedCount++] = s;
        }
        return s;
    }

    private void again(int order, Consumer<OrderedSubmitNodeCollector> call) {
        if (callCount == calls.length) calls = Arrays.copyOf(calls, callCount * 2);
        calls[callCount++] = main -> call.accept(main.order(order));
    }

    /** On the game thread only: a stack that holds the pose a call was made with. */
    private static final PoseStack AGAIN = new PoseStack();

    private static PoseStack again(PoseStack.Pose pose) {
        AGAIN.last().set(pose);
        return AGAIN;
    }

    // ---------------------------------------------------------------- the collector

    static boolean now(RenderType type) {
        return !type.isOutline() && type != RenderTypes.waterMask() && (type.forceSolidModelPhase() || !type.hasBlending()) && type.primitiveTopology() == PrimitiveTopology.QUADS
                && !type.sortOnUpload();
    }

    private static boolean later(RenderType type) {
        return !type.isOutline() && type != RenderTypes.waterMask() && type.hasBlending() && !type.forceSolidModelPhase() && type.primitiveTopology() == PrimitiveTopology.QUADS;
    }

    /** How many of them this hand has written. */
    long sortedLayers;

    /** Drawn with the solid ones but sorted by the game when it is sent off: banner patterns, cracks in wolf armour. */
    private static boolean sorted(RenderType type) {
        return !type.isOutline() && type != RenderTypes.waterMask() && type.sortOnUpload() && (type.forceSolidModelPhase() || !type.hasBlending()) && type.primitiveTopology() == PrimitiveTopology.QUADS;
    }

    /** A blended or sorted model: its vertices are written now, the game sorts them and draws them when their turn comes. */
    private void blended(boolean solid, int order, Model<?> model, Object state, PoseStack at, RenderType type, int light, int overlay, int kind, int tint, UvMapping uv) {
        while (late.size() <= kind) late.add(new IdentityHashMap<>());
        Sheet s = late.get(kind).get(type);
        if (s == null) {
            late.get(kind).put(type, s = new Sheet(type, 0, kind, false));
            s.late = true;
            sheets.add(s);
        }
        use(s);
        int from = s.vertices();
        write(s, model, state, at, light, overlay, tint, uv);
        int to = s.vertices();
        if (to == from) return;
        if (solid) sortedLayers++;
        Crowd.Late node = new Crowd.Late(s, from, to, solid ? 0 : TranslucentSubmit.computeDistanceToCameraSq(at.last().pose()));
        if (callCount == calls.length) calls = Arrays.copyOf(calls, callCount * 2);
        calls[callCount++] = solid ? main -> main.order(order).solid.submit(node) : main -> main.order(order).translucentModels.submit(node);
    }

    private <S> void model(int order, Model<? super S> model, S state, PoseStack at, RenderType type, int light, int overlay, int tint, UvMapping uv, int outline) {
        Tagging.Tagger t = Tagging.tagger;
        int over = t == null ? overlay : t.overlay(overlay), kind = t == null ? 0 : t.kind(over);
        boolean solid = outline == 0 && t == null && sorted(type);   // with a shader pack every kind of mob is drawn for itself: the game batches these
        if (solid || outline == 0 && later(type)) {
            blended(solid, order, model, state, at, type, light, over, kind, tint, uv);
            return;
        }
        if (outline != 0 || !now(type)) {
            PoseStack.Pose pose = at.last().copy();
            again(order, c -> c.submitModel(model, state, again(pose), type, light, over, tint, uv, outline));
            return;
        }
        write(sheet(type, order, kind), model, state, at, light, over, tint, uv);
    }

    @SuppressWarnings("unchecked")
    private void write(Sheet to, Model<?> model, Object state, PoseStack at, int light, int overlay, int tint, UvMapping uv) {
        Model<Object> m = (Model<Object>) model;
        if (Crowd.owns(this, model.antimatter$owner)) {
            pose(to, m, state, at, light, overlay, tint, uv);
        } else {
            synchronized (model) { // a model the items of all cores share
                pose(to, m, state, at, light, overlay, tint, uv);
            }
        }
    }

    private static void pose(Sheet to, Model<Object> model, Object state, PoseStack at, int light, int overlay, int tint, UvMapping uv) {
        if (model.antimatter$posed != state) {
            model.antimatter$posed = null;
            model.setupAnim(state);
            model.antimatter$posed = state;
        }
        // chests, bells, pots, shields: their materials never show the back of a face
        boolean looking = to.culls && !to.late && looking();
        if (looking) FastModel.looking(true);
        try {
            model.renderToBuffer(at, uv == null ? to.open : uv.wrap(to.open), light, overlay, tint); // the box writer puts a sprite's place in by itself (model/Sprites)
        } finally {
            if (looking) FastModel.looking(false);
        }
    }

    private final ItemSheet.Pen pen = new ItemSheet.Pen();

    /** Everything here is drawn for the camera at the origin, except when a shader pack also draws it for the sun. */
    private static boolean looking() {
        return Tagging.tagger == null && !ShaderBridge.packActive();
    }

    private void item(int order, PoseStack at, ItemDisplayContext context, int light, int overlay, int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
        boolean simple = outline == 0 && quads.translucent().isEmpty() && foil != ItemStackRenderState.FoilType.SPECIAL;
        ItemSheet whole = simple ? ItemSheet.solid(quads) : null;
        boolean bare = foil == ItemStackRenderState.FoilType.NONE;
        if (whole != null) simple = bare ? whole.plainNow : whole.glintNow;
        else if (simple) for (BakedQuad q : quads.solid()) simple &= now(foil == ItemStackRenderState.FoilType.NONE ? q.materialInfo().itemRenderType() : q.materialInfo().itemGlintRenderType());
        PoseStack.Pose pose = at.last();
        Tagging.Tagger tags = Tagging.tagger;
        int over = tags == null ? overlay : tags.overlay(overlay), kind = tags == null ? 0 : tags.kind(over);
        if (!simple) {
            PoseStack.Pose copy = pose.copy();
            again(order, c -> c.submitItem(again(copy), context, light, over, outline, tints, quads, foil));
            return;
        }
        if (whole != null) {
            pen.begin(pose, whole.culls && looking());
            RenderType[] types = bare ? whole.plain : whole.glint;
            for (int i = 0, from = 0; i < types.length; from = whole.ends[i++]) whole.write(sheet(types[i], order, kind).open, pen, from, whole.ends[i], light, over, tints);
            return;
        }
        quad.setLightCoords(light);
        quad.setOverlayCoords(over);
        List<BakedQuad> list = quads.solid();
        for (int i = 0, n = list.size(); i < n; i++) {
            BakedQuad q = list.get(i);
            BakedQuad.MaterialInfo m = q.materialInfo();
            int t = m.isTinted() ? m.tintIndex() : -1;
            quad.setColor(t >= 0 && t < tints.length ? tints[t] : -1);
            sheet(foil == ItemStackRenderState.FoilType.NONE ? m.itemRenderType() : m.itemGlintRenderType(), order, kind).open.putBakedQuad(pose, q, quad);
        }
    }

    private void block(int order, PoseStack at, RenderType type, List<BlockStateModelPart> parts, int[] tints, int light, int overlay, int outline) {
        Tagging.Tagger t = Tagging.tagger;
        int over = t == null ? overlay : t.overlay(overlay);
        if (outline != 0 || !now(type) || !Meshes.plain(parts)) {
            PoseStack.Pose pose = at.last().copy();
            List<BlockStateModelPart> kept = List.copyOf(parts);
            again(order, c -> c.submitBlockModel(again(pose), type, kept, tints, light, over, outline));
            return;
        }
        quad.setLightCoords(light);
        quad.setOverlayCoords(over);
        BufferBuilder to = sheet(type, order, t == null ? 0 : t.kind(over)).open;
        boolean ready = false;
        for (int i = 0, n = parts.size(); i < n; i++) {
            ItemSheet whole = ItemSheet.block(parts.get(i));
            if (whole != null) {
                if (!ready) pen.begin(at.last(), type.nonOitPipeline.isCull() && looking());
                ready = true;
                if (whole.write(to, pen, 0, whole.faces, light, over, tints)) continue;
            }
            BlockModelFeatureRenderer.putPartQuads(parts.get(i), at.last(), quad, -1, tints, to);
        }
    }

    /** A map or a mark on it: the caller's own few vertices, written at once. */
    private void flat(int order, PoseStack at, RenderType type, CustomGeometryRenderer geometry) {
        Tagging.Tagger t = Tagging.tagger;
        if (order != 0 || t != null || !MapPages.free(type)) {
            PoseStack.Pose pose = at.last().copy();
            CustomGeometryRenderer tagged = t == null ? geometry : t.geometry(geometry);
            again(order, c -> c.submitCustomGeometry(again(pose), type, tagged));
            return;
        }
        Sheet s = flat.get(type);
        if (s == null) {
            flat.put(type, s = new Sheet(type, 0, 0, false));
            s.flat = true;
            sheets.add(s);
        }
        geometry.render(at.last(), use(s).open);
    }

    /** The round shadow on the ground, corner by corner as the game writes it. */
    private void shadow(PoseStack at, float radius, List<EntityRenderState.ShadowPiece> pieces) {
        if (shadows == null) {
            shadows = new Sheet(RenderTypes.entityShadow(net.minecraft.resources.Identifier.withDefaultNamespace("textures/misc/shadow.png")), 0, 0, true);
            sheets.add(shadows);
        }
        BufferBuilder to = use(shadows).open;
        Matrix4f m = at.last().pose();
        for (int i = 0, n = pieces.size(); i < n; i++) {
            EntityRenderState.ShadowPiece p = pieces.get(i);
            var box = p.shapeBelow().bounds();
            float x0 = p.relativeX() + (float) box.minX, x1 = p.relativeX() + (float) box.maxX, y = p.relativeY() + (float) box.minY, z0 = p.relativeZ() + (float) box.minZ, z1 = p.relativeZ() + (float) box.maxZ;
            float u0 = -x0 / 2.0F / radius + 0.5F, u1 = -x1 / 2.0F / radius + 0.5F, v0 = -z0 / 2.0F / radius + 0.5F, v1 = -z1 / 2.0F / radius + 0.5F;
            int color = ARGB.white(p.alpha());
            corner(to, m, color, x0, y, z0, u0, v0);
            corner(to, m, color, x0, y, z1, u0, v1);
            corner(to, m, color, x1, y, z1, u1, v1);
            corner(to, m, color, x1, y, z0, u1, v0);
        }
    }

    private final org.joml.Vector3f point = new org.joml.Vector3f();

    private void corner(BufferBuilder to, Matrix4f m, int color, float x, float y, float z, float u, float v) {
        m.transformPosition(x, y, z, point);
        to.addVertex(point.x, point.y, point.z, color, u, v, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 15728880, 0.0F, 1.0F, 0.0F);
    }

    @Override
    public OrderedSubmitNodeCollector order(int order) {
        int i = order - LOW;
        if (i < 0) throw new IllegalStateException("order " + order);
        if (i >= ordered.length) ordered = Arrays.copyOf(ordered, i * 2);
        Ordered o = ordered[i];
        return o != null ? o : (ordered[i] = new Ordered(order));
    }

    @Override
    public void submitShadow(PoseStack at, float radius, List<EntityRenderState.ShadowPiece> pieces) {
        shadow(at, radius, pieces);
    }

    @Override
    public void submitNameTag(PoseStack at, Vec3 attachment, int offset, Component name, boolean seeThrough, int light, CameraRenderState camera) {
        order(0).submitNameTag(at, attachment, offset, name, seeThrough, light, camera);
    }

    @Override
    public void submitText(PoseStack at, float x, float y, FormattedCharSequence string, boolean shadow, Font.DisplayMode mode, int light, int color, int background, int outline) {
        order(0).submitText(at, x, y, string, shadow, mode, light, color, background, outline);
    }

    @Override
    public void submitTextBackground(PoseStack at, float x0, float y0, float x1, float y1, int color, Font.DisplayMode mode, int light) {
        order(0).submitTextBackground(at, x0, y0, x1, y1, color, mode, light);
    }

    @Override
    public void submitFlame(PoseStack at, EntityRenderState state, Quaternionf rotation) {
        order(0).submitFlame(at, state, rotation);
    }

    @Override
    public void submitLeash(PoseStack at, EntityRenderState.LeashState leash) {
        order(0).submitLeash(at, leash);
    }

    @Override
    public <S> void submitModel(Model<? super S> model, S state, PoseStack at, RenderType type, int light, int overlay, int tint, UvMapping uv, int outline) {
        model(0, model, state, at, type, light, overlay, tint, uv, outline);
    }

    @Override
    public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack at, RenderType type, int light, int overlay, int tint, ModelFeatureRenderer.CrumblingOverlay crumbling) {
        order(0).submitCrumblingOverlay(model, state, at, type, light, overlay, tint, crumbling);
    }

    @Override
    public void submitMovingBlock(PoseStack at, MovingBlockRenderState block, int outline) {
        order(0).submitMovingBlock(at, block, outline);
    }

    @Override
    public void submitBlockModel(PoseStack at, RenderType type, List<BlockStateModelPart> parts, int[] tints, int light, int overlay, int outline) {
        block(0, at, type, parts, tints, light, overlay, outline);
    }

    @Override
    public void submitBreakingBlockModel(PoseStack at, List<BlockStateModelPart> parts, int progress, boolean translucent) {
        order(0).submitBreakingBlockModel(at, parts, progress, translucent);
    }

    @Override
    public void submitShapeOutline(PoseStack at, VoxelShape shape, RenderType type, int color, float width, boolean afterTerrain) {
        order(0).submitShapeOutline(at, shape, type, color, width, afterTerrain);
    }

    @Override
    public void submitItem(PoseStack at, ItemDisplayContext context, int light, int overlay, int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
        item(0, at, context, light, overlay, outline, tints, quads, foil);
    }

    @Override
    public void submitCustomGeometry(PoseStack at, RenderType type, CustomGeometryRenderer geometry) {
        flat(0, at, type, geometry);
    }

        /** Fabric API: faces of its own kind ({@code fabric/Meshes}) are drawn by Fabric API, in their turn. */
        public void submitBlockModel(PoseStack at, java.util.function.Function<net.minecraft.client.renderer.chunk.ChunkSectionLayer, RenderType> types, boolean translucent, List<BlockStateModelPart> parts, net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh mesh, int[] tints, int light, int overlay, int outline) {
            PoseStack.Pose pose = at.last().copy();
            List<BlockStateModelPart> kept = List.copyOf(parts);
            again(0, c -> Meshes.fabric(c).submitBlockModel(again(pose), types, translucent, kept, mesh, tints, light, overlay, outline));
        }

        public void submitItem(PoseStack at, ItemDisplayContext context, int light, int overlay, int outline, int[] tints, ItemQuads quads, net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh mesh, ItemStackRenderState.FoilType foil) {
            PoseStack.Pose pose = at.last().copy();
            again(0, c -> Meshes.fabric(c).submitItem(again(pose), context, light, overlay, outline, tints, quads, mesh, foil));
        }

    @Override
    public void submitQuadParticleGroup(QuadParticleRenderState particles) {
        order(0).submitQuadParticleGroup(particles);
    }

    @Override
    public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {
        order(0).submitGizmoPrimitives(group, camera, onTop);
    }

    /** The same for one of the game's numbered layers. */
    private final class Ordered implements OrderedSubmitNodeCollector {
        private final int order;

        Ordered(int order) {
            this.order = order;
        }

        @Override
        public void submitShadow(PoseStack at, float radius, List<EntityRenderState.ShadowPiece> pieces) {
            if (order == 0) {
                shadow(at, radius, pieces);
                return;
            }
            PoseStack.Pose pose = at.last().copy();
            again(order, c -> c.submitShadow(again(pose), radius, pieces));
        }

        @Override
        public void submitNameTag(PoseStack at, Vec3 attachment, int offset, Component name, boolean seeThrough, int light, CameraRenderState camera) {
            if (attachment == null) return;
            PoseStack.Pose pose = at.last().copy();
            again(order, c -> c.submitNameTag(again(pose), attachment, offset, name, seeThrough, light, camera));
        }

        @Override
        public void submitText(PoseStack at, float x, float y, FormattedCharSequence string, boolean shadow, Font.DisplayMode mode, int light, int color, int background, int outline) {
            PoseStack.Pose pose = at.last().copy();
            again(order, c -> c.submitText(again(pose), x, y, string, shadow, mode, light, color, background, outline));
        }

        @Override
        public void submitTextBackground(PoseStack at, float x0, float y0, float x1, float y1, int color, Font.DisplayMode mode, int light) {
            PoseStack.Pose pose = at.last().copy();
            again(order, c -> c.submitTextBackground(again(pose), x0, y0, x1, y1, color, mode, light));
        }

        @Override
        public void submitFlame(PoseStack at, EntityRenderState state, Quaternionf rotation) {
            PoseStack.Pose pose = at.last().copy();
            again(order, c -> c.submitFlame(again(pose), state, rotation));
        }

        @Override
        public void submitLeash(PoseStack at, EntityRenderState.LeashState leash) {
            PoseStack.Pose pose = at.last().copy();
            again(order, c -> c.submitLeash(again(pose), leash));
        }

        @Override
        public <S> void submitModel(Model<? super S> model, S state, PoseStack at, RenderType type, int light, int overlay, int tint, UvMapping uv, int outline) {
            model(order, model, state, at, type, light, overlay, tint, uv, outline);
        }

        @Override
        public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack at, RenderType type, int light, int overlay, int tint, ModelFeatureRenderer.CrumblingOverlay crumbling) {
            PoseStack.Pose pose = at.last().copy();
            Tagging.Tagger t = Tagging.tagger;
            int over = t == null ? overlay : t.overlay(overlay);
            again(order, c -> c.submitCrumblingOverlay(model, state, again(pose), type, light, over, tint, crumbling));
        }

        @Override
        public void submitMovingBlock(PoseStack at, MovingBlockRenderState block, int outline) {
            PoseStack.Pose pose = at.last().copy();
            Tagging.Tagger t = Tagging.tagger;
            if (t != null) t.moving(block);
            again(order, c -> c.submitMovingBlock(again(pose), block, outline));
        }

        @Override
        public void submitBlockModel(PoseStack at, RenderType type, List<BlockStateModelPart> parts, int[] tints, int light, int overlay, int outline) {
            block(order, at, type, parts, tints, light, overlay, outline);
        }

        @Override
        public void submitBreakingBlockModel(PoseStack at, List<BlockStateModelPart> parts, int progress, boolean translucent) {
            PoseStack.Pose pose = at.last().copy();
            List<BlockStateModelPart> kept = List.copyOf(parts);
            again(order, c -> c.submitBreakingBlockModel(again(pose), kept, progress, translucent));
        }

        @Override
        public void submitShapeOutline(PoseStack at, VoxelShape shape, RenderType type, int color, float width, boolean afterTerrain) {
            PoseStack.Pose pose = at.last().copy();
            again(order, c -> c.submitShapeOutline(again(pose), shape, type, color, width, afterTerrain));
        }

        @Override
        public void submitItem(PoseStack at, ItemDisplayContext context, int light, int overlay, int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
            item(order, at, context, light, overlay, outline, tints, quads, foil);
        }

        @Override
        public void submitCustomGeometry(PoseStack at, RenderType type, CustomGeometryRenderer geometry) {
            flat(order, at, type, geometry);
        }

        @Override
        public void submitQuadParticleGroup(QuadParticleRenderState particles) {
            again(order, c -> c.submitQuadParticleGroup(particles));
        }

        @Override
        public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {
            again(order, c -> c.submitGizmoPrimitives(group, camera, onTop));
        }
    }
}
