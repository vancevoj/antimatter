package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import ee.vance.antimatter.mixin.model.BufferBuilderModelAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.BlockModelFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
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
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes what a renderer hands in as vertices that can be kept (see {@link Resting}): solid models and plain text. For
 * anything else {@link #end} says no and the thing stays with the game.
 */
final class Scribe implements SubmitNodeCollector {
    /** One render type: its vertices, and which thing wrote which stretch. */
    static final class Sheet {
        final RenderType type;
        private final ByteBufferBuilder bytes = new ByteBufferBuilder(8192);
        BufferBuilder open;
        Resting.Entry[] of = new Resting.Entry[32];
        int[] from = new int[32], to = new int[32];
        int count, start = -1;

        Sheet(RenderType type) {
            this.type = type;
        }

        int vertices() {
            return open == null ? 0 : ((BufferBuilderModelAccess) (Object) open).antimatter$mVertices();
        }

        void copyTo(long at, int size) {
            try (var mesh = open.buildOrThrow()) {
                var data = mesh.vertexBuffer();
                if (data.remaining() != size) throw new IllegalStateException(data.remaining() + " bytes instead of " + size);
                MemoryUtil.memCopy(MemoryUtil.memAddress(data), at, size);
            }
            open = null;
        }

        void clear() {
            if (open != null) {
                var mesh = open.build();
                if (mesh != null) mesh.close();
                open = null;
            }
            Arrays.fill(of, 0, count, null);
            count = 0;
            start = -1;
        }
    }

    private final Map<RenderType, Sheet> byType = new IdentityHashMap<>();
    private final List<Sheet> sheets = new ArrayList<>();
    private Resting.Entry entry;
    private boolean fits;
    private final QuadInstance quad = new QuadInstance();

    void begin(Resting.Entry e) {
        entry = e;
        fits = true;
        for (Sheet s : sheets) s.start = -1;
    }

    /** True: everything it handed in can be kept. */
    boolean end() {
        for (Sheet s : sheets) {
            if (s.start < 0) continue;
            int now = s.vertices();
            if (!fits || now == s.start) continue; // what a refused thing wrote stays unused
            if (s.count == s.of.length) {
                s.of = Arrays.copyOf(s.of, s.count * 2);
                s.from = Arrays.copyOf(s.from, s.count * 2);
                s.to = Arrays.copyOf(s.to, s.count * 2);
            }
            s.of[s.count] = entry;
            s.from[s.count] = s.start;
            s.to[s.count++] = now;
        }
        entry = null;
        return fits;
    }

    List<Sheet> sheets() {
        return sheets;
    }

    private BufferBuilder sheet(RenderType type) {
        Sheet s = byType.get(type);
        if (s == null) {
            byType.put(type, s = new Sheet(type));
            sheets.add(s);
        }
        if (s.open == null) s.open = new BufferBuilder(s.bytes, type.primitiveTopology(), type.format());
        if (s.start < 0) s.start = s.vertices();
        return s.open;
    }

    private void no() {
        fits = false;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <S> void submitModel(Model<? super S> model, S state, PoseStack at, RenderType type, int light, int overlay, int tint, UvMapping uv, int outline) {
        if (outline != 0 || !solid(type)) {
            no();
            return;
        }
        BufferBuilder to = sheet(type);
        synchronized (model) { // the models of items are shared with the crowd's cores
            ((Model<Object>) (Model<?>) model).setupAnim(state);
            model.antimatter$posed = null;
            model.renderToBuffer(at, uv == null ? to : uv.wrap(to), light, overlay, tint);
        }
    }

    @Override
    public void submitText(PoseStack at, float x, float y, FormattedCharSequence string, boolean shadow, Font.DisplayMode mode, int light, int color, int background, int outline) {
        // What the game draws among the solid things, and nothing that changes from frame to frame.
        if (ARGB.alpha(color) != 255 || ARGB.alpha(background) != 0 || mode == Font.DisplayMode.SEE_THROUGH || !string.accept((i, style, c) -> !style.isObfuscated())) {
            no();
            return;
        }
        Font font = Minecraft.getInstance().font;
        Matrix4f pose = at.last().pose();
        if (outline == 0) {
            font.prepareText(string, x, y, color, shadow, false, background).visit(new Glyphs(pose, light, mode));
        } else {
            font.prepare8xTextOutline(string, x, y, outline).visit(new Glyphs(pose, light, Font.DisplayMode.NORMAL));
            font.prepareText(string, x, y, color, false, false, 0).visit(new Glyphs(pose, light, Font.DisplayMode.POLYGON_OFFSET));
        }
    }

    private final class Glyphs implements Font.GlyphVisitor {
        private final Matrix4f pose;
        private final int light;
        private final Font.DisplayMode mode;

        Glyphs(Matrix4f pose, int light, Font.DisplayMode mode) {
            this.pose = pose;
            this.light = light;
            this.mode = mode;
        }

        @Override
        public void acceptRenderable(TextRenderable r) {
            RenderType type = r.renderType(mode);
            if (r.getClass().getNestHost() != BakedSheetGlyph.class || type.primitiveTopology() != PrimitiveTopology.QUADS) no(); // heads and icons in a text come later or move
            else r.render(pose, sheet(type), light, false);
        }
    }

    @Override
    public OrderedSubmitNodeCollector order(int order) {
        if (order != 0) no();
        return this;
    }

    @Override
    public void submitShadow(PoseStack at, float radius, List<EntityRenderState.ShadowPiece> pieces) {
        no();
    }

    @Override
    public void submitNameTag(PoseStack at, Vec3 attachment, int offset, Component name, boolean seeThrough, int light, CameraRenderState camera) {
        no();
    }

    @Override
    public void submitTextBackground(PoseStack at, float x0, float y0, float x1, float y1, int color, Font.DisplayMode mode, int light) {
        no();
    }

    @Override
    public void submitFlame(PoseStack at, EntityRenderState state, Quaternionf rotation) {
        no();
    }

    @Override
    public void submitLeash(PoseStack at, EntityRenderState.LeashState leash) {
        no();
    }

    @Override
    public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack at, RenderType type, int light, int overlay, int tint, ModelFeatureRenderer.CrumblingOverlay crumbling) {
        no();
    }

    @Override
    public void submitMovingBlock(PoseStack at, MovingBlockRenderState block, int outline) {
        no();
    }

    private static boolean solid(RenderType type) {
        return !type.isOutline() && type != RenderTypes.waterMask() && !type.hasBlending() && !type.sortOnUpload() && type.primitiveTopology() == PrimitiveTopology.QUADS;
    }

    @Override
    public void submitBlockModel(PoseStack at, RenderType type, List<BlockStateModelPart> parts, int[] tints, int light, int overlay, int outline) {
        if (outline != 0 || !solid(type)) {
            no();
            return;
        }
        quad.setLightCoords(light);
        quad.setOverlayCoords(overlay);
        BufferBuilder to = sheet(type);
        for (int i = 0, n = parts.size(); i < n; i++) BlockModelFeatureRenderer.putPartQuads(parts.get(i), at.last(), quad, -1, tints, to);
    }

    @Override
    public void submitBreakingBlockModel(PoseStack at, List<BlockStateModelPart> parts, int progress, boolean translucent) {
        no();
    }

    @Override
    public void submitShapeOutline(PoseStack at, VoxelShape shape, RenderType type, int color, float width, boolean afterTerrain) {
        no();
    }

    @Override
    public void submitItem(PoseStack at, ItemDisplayContext context, int light, int overlay, int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
        if (outline != 0 || !quads.translucent().isEmpty() || foil == ItemStackRenderState.FoilType.SPECIAL) {
            no();
            return;
        }
        quad.setLightCoords(light);
        quad.setOverlayCoords(overlay);
        List<BakedQuad> list = quads.solid();
        for (int i = 0, n = list.size(); i < n; i++) {
            BakedQuad q = list.get(i);
            BakedQuad.MaterialInfo m = q.materialInfo();
            RenderType type = foil == ItemStackRenderState.FoilType.NONE ? m.itemRenderType() : m.itemGlintRenderType(); // the glint moves by a matrix that is made anew in every frame
            if (!solid(type)) {
                no();
                return;
            }
            int t = m.isTinted() ? m.tintIndex() : -1;
            quad.setColor(t >= 0 && t < tints.length ? tints[t] : -1);
            sheet(type).putBakedQuad(at.last(), q, quad);
        }
    }

    @Override
    public void submitCustomGeometry(PoseStack at, RenderType type, CustomGeometryRenderer geometry) {
        no();
    }

    @Override
    public void submitQuadParticleGroup(QuadParticleRenderState particles) {
        no();
    }

    @Override
    public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {
        no();
    }
}
