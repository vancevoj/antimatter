package ee.vance.antimatter.fx;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Startup proof of the text layout cache: a corpus of strings and styled sequences (colours, bold, italic, underline,
 * strikethrough, legacy codes, other fonts, wide characters, empty text), with and without shadow and background, in
 * every display mode, under two matrices, drawn by vanilla and then three times by the cache (laid out, kept, drawn
 * from the layout). Every buffer request and every vertex byte must be the same.
 */
final class TextSelfTest {
    static int cases;

    private TextSelfTest() {
    }

    /** Null when everything matched, else the first difference. */
    static String run(Font font) {
        List<Object> texts = new ArrayList<>();
        texts.add("Hello World 0123456789 !?");
        texts.add("§cRed §lBold§r plain §oitalic §mstrike§r §nunder §9blue");
        texts.add("Ünïcödé ✓ 漢字 😀 end");
        texts.add("");
        texts.add("  spaced   out  ");
        MutableComponent c = Component.literal("Lvl 5 ").withStyle(Style.EMPTY.withColor(0xAAAAAA))
                .append(Component.literal("Zombie").withStyle(s -> s.withBold(true).withColor(TextColor.fromRgb(0xFF5555))))
                .append(Component.literal(" under").withStyle(s -> s.withUnderlined(true).withItalic(true)))
                .append(Component.literal(" strike").withStyle(s -> s.withStrikethrough(true).withColor(0x55FF55)));
        texts.add(c.getVisualOrderText());
        texts.add(Component.literal("uniform font").withStyle(s -> s.withFont(ResourceLocation.withDefaultNamespace("uniform"))).getVisualOrderText());
        texts.add(Component.literal("alt font").withStyle(s -> s.withFont(ResourceLocation.withDefaultNamespace("alt"))).getVisualOrderText());
        texts.add(FormattedCharSequence.forward("plain sequence §cnot a code", Style.EMPTY.withBold(true)));
        Matrix4f[] poses = {new Matrix4f(), new Matrix4f().translate(3.5F, -2.25F, 0.5F).rotateY(0.7F).scale(0.025F, -0.025F, 0.025F)};
        int[] colors = {0xFFFFFFFF, 0x20FFFFFF, 0x00FF8800, 0xFF404040};
        Font.DisplayMode[] modes = Font.DisplayMode.values();
        cases = 0;
        for (Object t : texts) {
            for (Matrix4f pose : poses) {
                for (int m = 0; m < modes.length; m++) {
                    for (int v = 0; v < 4; v++) {
                        boolean shadow = (v & 1) != 0;
                        int bg = (v & 2) != 0 ? 0x40000000 : 0;
                        int color = colors[(m + v) % colors.length];
                        int light = v == 3 ? 0x00F000F0 : 0x00500020;
                        Font.DisplayMode mode = modes[m];
                        Capture ref = new Capture();
                        try {
                            int[] refEnd = new int[1];
                            TextLayout.vanillaRun(() -> refEnd[0] = draw(font, t, color, shadow, pose, ref, mode, bg, light));
                            for (int k = 0; k < 3; k++) {
                                Capture ours = new Capture();
                                try {
                                    int end = draw(font, t, color, shadow, pose, ours, mode, bg, light);
                                    cases++;
                                    String why = ref.differs(ours);
                                    if (why == null && end != refEnd[0]) {
                                        why = "end x " + end + " vs " + refEnd[0];
                                    }
                                    if (why != null) {
                                        return why + " (text " + t + ", mode " + mode + ", shadow " + shadow + ", background " + bg + ", draw " + k + ")";
                                    }
                                } finally {
                                    ours.close();
                                }
                            }
                        } finally {
                            ref.close();
                        }
                    }
                }
            }
        }
        return null;
    }

    private static int draw(Font font, Object t, int color, boolean shadow, Matrix4f pose, MultiBufferSource source, Font.DisplayMode mode, int bg, int light) {
        if (t instanceof String s) {
            return font.drawInBatch(s, 1.0F, 2.0F, color, shadow, pose, source, mode, bg, light, false);
        }
        return font.drawInBatch((FormattedCharSequence) t, 1.0F, 2.0F, color, shadow, pose, source, mode, bg, light);
    }

    /** Keeps every buffer it hands out; nothing is drawn. */
    private static final class Capture implements MultiBufferSource {
        final Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();
        final List<ByteBufferBuilder> memory = new ArrayList<>();
        final List<RenderType> requests = new ArrayList<>();

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            requests.add(type);
            return builders.computeIfAbsent(type, k -> {
                ByteBufferBuilder m = new ByteBufferBuilder(1024);
                memory.add(m);
                return new BufferBuilder(m, k.mode(), k.format());
            });
        }

        Map<RenderType, byte[]> bytes() {
            Map<RenderType, byte[]> out = new LinkedHashMap<>();
            for (Map.Entry<RenderType, BufferBuilder> e : builders.entrySet()) {
                MeshData md = e.getValue().build();
                byte[] b = new byte[0];
                if (md != null) {
                    try (md) {
                        ByteBuffer v = md.vertexBuffer();
                        b = new byte[v.remaining()];
                        v.get(b);
                    }
                }
                out.put(e.getKey(), b);
            }
            builders.clear();
            return out;
        }

        private Map<RenderType, byte[]> kept;

        String differs(Capture o) {
            if (!requests.equals(o.requests)) {
                return "buffer requests " + requests.size() + " vs " + o.requests.size();
            }
            if (kept == null) {
                kept = bytes(); // the reference is compared with several runs: build it once
            }
            Map<RenderType, byte[]> a = kept;
            Map<RenderType, byte[]> b = o.bytes();
            if (!a.keySet().equals(b.keySet())) {
                return "render types differ";
            }
            for (Map.Entry<RenderType, byte[]> e : a.entrySet()) {
                if (!Arrays.equals(e.getValue(), b.get(e.getKey()))) {
                    return "vertex bytes differ in " + e.getKey();
                }
            }
            return null;
        }

        void close() {
            for (BufferBuilder bb : builders.values()) {
                MeshData md = bb.build();
                if (md != null) {
                    md.close();
                }
            }
            builders.clear();
            memory.forEach(ByteBufferBuilder::close);
        }
    }
}
