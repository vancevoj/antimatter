package ee.vance.antimatter.replay;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;

import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * What we may do with the vertices of one {@link RenderType}.
 *
 * <ul>
 * <li>{@code replayable}: quads or triangles with the position first, so recorded bytes can be copied back (T1).</li>
 * <li>{@code orderFree}: order independent inside a batch (no blending, depth test LEQUAL, depth write on, no sort,
 *     vanilla's own draw), so it can live in a per-section GPU buffer and be drawn later in one call.</li>
 * <li>{@code exactOrder}: one of the fixed sheets vanilla flushes right after the block entity loop. Our section
 *     draws happen at that exact point, so draw order relative to every other draw is unchanged.</li>
 * </ul>
 * Whether a run actually goes to a section buffer is decided per stream ({@link Stream}): exact-order sheets always,
 * other order-free types only with replay.anyOpaque and only when the block entity has no blended output at all.
 */
public final class TypeInfo {
    private static final Map<RenderType, TypeInfo> CACHE = new IdentityHashMap<>();
    private static int nextId = 1;
    private static Set<RenderType> exactSet;
    private static Field stateField;
    private static Field transparencyField;
    private static Field depthField;
    private static Field writeMaskField;
    private static Field colorLogicField;
    private static boolean reflectionFailed;

    final RenderType type;
    final int id;
    final int stride;
    final boolean replayable;
    final boolean orderFree;
    final boolean exactOrder;
    /** Every element is one vanilla knows, so a vertex can be re-emitted through the plain VertexConsumer calls. */
    final boolean genericOk;
    final int offColor;
    final int offUv0;
    final int offUv1;
    final int offUv2;
    final int offNormal;
    final String why;

    private TypeInfo(RenderType type) {
        this.type = type;
        this.id = nextId++;
        VertexFormat f = type.format();
        this.stride = f.getVertexSize();
        VertexFormat.Mode m = type.mode();
        boolean modeOk = m == VertexFormat.Mode.QUADS || m == VertexFormat.Mode.TRIANGLES;
        boolean posFirst = f.contains(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_POSITION) && f.getOffset(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_POSITION) == 0;
        this.replayable = modeOk && posFirst;
        boolean known = true;
        for (VertexFormatElement el : f.getElements()) {
            if (el != com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_POSITION && el != com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_COLOR && el != com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV0
                    && el != com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV1 && el != com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV2 && el != com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_NORMAL) {
                known = false;
            }
        }
        this.genericOk = known;
        this.offColor = f.contains(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_COLOR) ? f.getOffset(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_COLOR) : -1;
        this.offUv0 = f.contains(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV0) ? f.getOffset(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV0) : -1;
        this.offUv1 = f.contains(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV1) ? f.getOffset(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV1) : -1;
        this.offUv2 = f.contains(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV2) ? f.getOffset(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV2) : -1;
        this.offNormal = f.contains(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_NORMAL) ? f.getOffset(com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_NORMAL) : -1;
        if (exactSet == null) {
            // Identity set: several sheets are the same instance (sign and hanging sign share one).
            Set<RenderType> set = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            set.addAll(java.util.List.of(Sheets.solidBlockSheet(), Sheets.cutoutBlockSheet(), Sheets.bedSheet(), Sheets.shulkerBoxSheet(),
                    Sheets.signSheet(), Sheets.hangingSignSheet(), Sheets.chestSheet()));
            exactSet = set;
        }
        this.exactOrder = exactSet.contains(type);
        String opaque = opaqueReason(type);
        if (!replayable) {
            this.orderFree = false;
            this.why = "mode " + m + (posFirst ? "" : ", position not first");
        } else if (opaque != null) {
            this.orderFree = false;
            this.why = opaque;
        } else {
            this.orderFree = true;
            this.why = exactOrder ? "fixed sheet" : "opaque";
        }
    }

    /** Order independent inside a batch (shared with the B0 batcher). */
    public static boolean isOrderFree(RenderType type) {
        return of(type).orderFree;
    }

    static TypeInfo of(RenderType type) {
        TypeInfo t = CACHE.get(type);
        if (t == null) {
            t = new TypeInfo(type);
            CACHE.put(type, t);
        }
        return t;
    }

    static void clear() {
        CACHE.clear();
    }

    /** Null when order independent, else the reason it is not. */
    private static String opaqueReason(RenderType type) {
        if (type.sortOnUpload()) {
            return "sorted";
        }
        if (!type.getClass().getName().equals("net.minecraft.client.renderer.RenderType$CompositeRenderType")) {
            return "custom RenderType class " + type.getClass().getName();
        }
        try {
            if (reflectionFailed) {
                return "state not readable";
            }
            if (stateField == null) {
                stateField = type.getClass().getDeclaredField("state");
                stateField.setAccessible(true);
                Class<?> cs = RenderType.CompositeState.class;
                transparencyField = cs.getDeclaredField("transparencyState");
                depthField = cs.getDeclaredField("depthTestState");
                writeMaskField = cs.getDeclaredField("writeMaskState");
                colorLogicField = cs.getDeclaredField("colorLogicState");
                transparencyField.setAccessible(true);
                depthField.setAccessible(true);
                writeMaskField.setAccessible(true);
                colorLogicField.setAccessible(true);
            }
            Object state = stateField.get(type);
            if (transparencyField.get(state) != Shards.noTransparency()) {
                return "blended";
            }
            if (depthField.get(state) != Shards.lequalDepth()) {
                return "depth test " + depthField.get(state);
            }
            if (writeMaskField.get(state) != Shards.colorDepthWrite()) {
                return "write mask " + writeMaskField.get(state);
            }
            if (colorLogicField.get(state) != Shards.noColorLogic()) {
                return "color logic op";
            }
            return null;
        } catch (Throwable t) {
            reflectionFailed = true;
            return "state not readable: " + t;
        }
    }

    /** Access to vanilla's protected shard constants (identity compare). */
    private static final class Shards extends RenderStateShard {
        private Shards() {
            super("antimatter_probe", () -> {
            }, () -> {
            });
        }

        static Object noTransparency() {
            return NO_TRANSPARENCY;
        }

        static Object lequalDepth() {
            return LEQUAL_DEPTH_TEST;
        }

        static Object colorDepthWrite() {
            return COLOR_DEPTH_WRITE;
        }

        static Object noColorLogic() {
            return NO_COLOR_LOGIC;
        }
    }
}
