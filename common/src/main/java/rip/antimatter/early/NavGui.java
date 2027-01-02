package rip.antimatter.early;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL32C.*;

/**
 * Draws the early menus with the game's own shaders and textures, in GUI pixels like {@code GuiGraphics}: sprites with
 * their .mcmeta scaling (nine-slice, tile, stretch), tiled textures, fills, the bitmap font with its shadow, scissor;
 * and the menu background the way {@code Screen.renderBackground} draws it on the title (panorama and its overlay,
 * the box blur post chain with the menu blurriness option, then the tiled menu background).
 * The GL context must be current; every call sets the state it needs (the game's own state is saved by the caller).
 */
final class NavGui {
    private static final int MAX_QUADS = 8192;
    private static final int STRIDE = 24;

    final VanillaTitle vt;
    final NavFont font;
    int fbW, fbH, scale, guiW, guiH;
    private int target;
    private boolean video;

    /** The game's program for pictures drops what is nearly clear; the light of {@link Glow} fades out completely, so the video screen has the same one without that line. */
    private Program plain, soft;

    private record Program(int id, int proj, int view, int mod, int sampler) {
        static Program of(int id) {
            return new Program(id, glGetUniformLocation(id, "ProjMat"), glGetUniformLocation(id, "ModelViewMat"), glGetUniformLocation(id, "ColorModulator"), glGetUniformLocation(id, "Sampler0"));
        }
    }

    private int vao, vbo, ebo;
    private final ByteBuffer verts = BufferUtils.createByteBuffer(MAX_QUADS * 4 * STRIDE);
    private int quads;
    private String batchTex;
    private Matrix4f proj = new Matrix4f(), view = new Matrix4f();

    private int blurProg, bProj, bIn, bOut, bDir, bRadius, bMul, bSampler, blurVao, blurVbo;
    private int fboA, texA, fboB, texB, blurW, blurH;

    private final Map<String, int[]> textures = new HashMap<>();
    private boolean scissorOn;

    private NavGui(VanillaTitle vt) {
        this.vt = vt;
        this.font = NavFont.load(vt);
    }

    static NavGui create(VanillaTitle vt) {
        NavGui g = new NavGui(vt);
        g.init();
        return g;
    }

    private void init() {
        plain = Program.of(link(vt.vsh(), vt.fsh(), "Position", "UV0", "Color"));
        vao = glGenVertexArrays();
        glBindVertexArray(vao);
        vbo = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, (long) MAX_QUADS * 4 * STRIDE, GL_STREAM_DRAW);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, STRIDE, 12);
        glVertexAttribPointer(2, 4, GL_UNSIGNED_BYTE, true, STRIDE, 20);
        glEnableVertexAttribArray(0);
        glEnableVertexAttribArray(1);
        glEnableVertexAttribArray(2);
        ebo = glGenBuffers();
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
        IntBuffer ib = BufferUtils.createIntBuffer(MAX_QUADS * 6);
        for (int q = 0; q < MAX_QUADS; q++) {
            int b = q * 4;
            ib.put(b).put(b + 1).put(b + 2).put(b + 2).put(b + 3).put(b);
        }
        ib.flip();
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
        glBindVertexArray(0);

        byte[] bv = vt.raw("assets/antimatter/shaders/early/blur.vsh");
        byte[] bf = vt.raw("assets/antimatter/shaders/early/blur.fsh");
        if (bv != null && bf != null) {
            blurProg = link(new String(bv, java.nio.charset.StandardCharsets.UTF_8), new String(bf, java.nio.charset.StandardCharsets.UTF_8),
                    "Position");
            bProj = glGetUniformLocation(blurProg, "ProjMat");
            bIn = glGetUniformLocation(blurProg, "InSize");
            bOut = glGetUniformLocation(blurProg, "OutSize");
            bDir = glGetUniformLocation(blurProg, "BlurDir");
            bRadius = glGetUniformLocation(blurProg, "Radius");
            bMul = glGetUniformLocation(blurProg, "RadiusMultiplier");
            bSampler = glGetUniformLocation(blurProg, "DiffuseSampler");
            blurVao = glGenVertexArrays();
            glBindVertexArray(blurVao);
            blurVbo = glGenBuffers();
            glBindBuffer(GL_ARRAY_BUFFER, blurVbo);
            glBufferData(GL_ARRAY_BUFFER, 4L * 3 * 4, GL_DYNAMIC_DRAW);
            glVertexAttribPointer(0, 3, GL_FLOAT, false, 12, 0);
            glEnableVertexAttribArray(0);
            glBindVertexArray(0);
        }
    }

    private static int link(String vs, String fs, String... attribs) {
        int v = compile(GL_VERTEX_SHADER, vs), f = compile(GL_FRAGMENT_SHADER, fs);
        int p = glCreateProgram();
        glAttachShader(p, v);
        glAttachShader(p, f);
        for (int i = 0; i < attribs.length; i++) {
            glBindAttribLocation(p, i, attribs[i]);
        }
        glLinkProgram(p);
        glDeleteShader(v);
        glDeleteShader(f);
        if (glGetProgrami(p, GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("early menu shader: " + glGetProgramInfoLog(p));
        }
        return p;
    }

    private static int compile(int type, String src) {
        int s = glCreateShader(type);
        glShaderSource(s, src);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("early menu shader: " + glGetShaderInfoLog(s));
        }
        return s;
    }

    // ---------------------------------------------------------------- frame

    /** Starts drawing into {@code fbo} ({@code fbW} by {@code fbH} pixels) at a GUI scale. */
    void begin(int fbo, int fbW, int fbH, int guiScale, boolean video) {
        this.video = video;
        this.target = fbo;
        this.fbW = fbW;
        this.fbH = fbH;
        this.scale = Math.max(1, guiScale);
        this.guiW = (int) Math.ceil((double) fbW / scale);
        this.guiH = (int) Math.ceil((double) fbH / scale);
        proj = new Matrix4f().setOrtho(0.0F, (float) fbW / scale, (float) fbH / scale, 0.0F, 1000.0F, 21000.0F);
        view = new Matrix4f().translation(0.0F, 0.0F, -11000.0F);
        bindTarget();
        guiState();
        quads = 0;
        batchTex = null;
        scissorOn = false;
    }

    private void bindTarget() {
        glBindFramebuffer(GL_FRAMEBUFFER, target);
        glViewport(0, 0, fbW, fbH);
    }

    private void guiState() {
        glDisable(GL_DEPTH_TEST);
        glDepthMask(false);
        glDisable(GL_CULL_FACE);
        glDisable(GL_COLOR_LOGIC_OP);
        glDisable(GL_POLYGON_OFFSET_FILL);
        glDisable(GL_SCISSOR_TEST);
        glColorMask(true, true, true, true);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ZERO);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
    }

    void end() {
        flush();
        glDisable(GL_SCISSOR_TEST);
    }

    // ---------------------------------------------------------------- textures

    /** The texture for an asset path ("textures/gui/menu_background.png"), uploaded on first use; null if missing. */
    int[] texture(String key) {
        int[] t = textures.get(key);
        if (t != null) {
            return t[0] == 0 ? null : t;
        }
        if (key.equals("antimatter:white")) {
            whiteTexture();
            return textures.get(key);
        }
        VanillaTitle.Img img = vt.image(key);
        t = img == null ? new int[]{0, 1, 1} : upload(img);
        if (img != null && key.startsWith("textures/")) {
            // As SimpleTexture: an image whose .mcmeta asks for blur is sampled linearly (the title logo).
            com.google.gson.JsonObject m = vt.meta(key);
            if (m != null && m.has("texture") && m.getAsJsonObject("texture").has("blur")
                    && m.getAsJsonObject("texture").get("blur").getAsBoolean()) {
                glBindTexture(GL_TEXTURE_2D, t[0]);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            }
        }
        textures.put(key, t);
        return t[0] == 0 ? null : t;
    }

    /** A texture made from an image the caller decoded (world and server icons), under its own key. */
    void putTexture(String key, VanillaTitle.Img img) {
        int[] old = textures.remove(key);
        if (old != null && old[0] != 0) {
            glDeleteTextures(old[0]);
        }
        textures.put(key, img == null ? new int[]{0, 1, 1} : upload(img));
    }

    boolean hasTexture(String key) {
        return textures.containsKey(key);
    }

    private static int[] upload(VanillaTitle.Img img) {
        int id = glGenTextures();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, id);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
        ByteBuffer b = BufferUtils.createByteBuffer(img.rgba().length);
        b.put(img.rgba()).flip();
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, img.w(), img.h(), 0, GL_RGBA, GL_UNSIGNED_BYTE, b);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT);
        return new int[]{id, img.w(), img.h()};
    }

    // ---------------------------------------------------------------- quads

    private void use(String key) {
        if (!key.equals(batchTex) || quads >= MAX_QUADS) {
            flush();
            batchTex = key;
        }
    }

    private void vertex(float x, float y, float z, float u, float v, int argb) {
        verts.putFloat(x).putFloat(y).putFloat(z).putFloat(u).putFloat(v);
        verts.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
    }

    /** The video screen is drawn in the look it has in the game ({@link Glow}); every other screen in Minecraft's own. */
    boolean glowing() {
        return video;
    }

    final Glow.Canvas light = new Glow.Canvas() {
        @Override
        public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
            whiteTexture();
            use("antimatter:white");
            vertex(x0, y0, 0, 0, 0, Tint.light(tl));
            vertex(x0, y1, 0, 0, 1, Tint.light(bl));
            vertex(x1, y1, 0, 1, 1, Tint.light(br));
            vertex(x1, y0, 0, 1, 0, Tint.light(tr));
            quads++;
        }

        @Override
        public void text(String words, float x, float y, float scale, int argb) {
            String s = Say.t(words);
            if (argb >>> 24 >= 5) glyphs(s, x, y, scale, Tint.words(argb));
        }

        @Override
        public int width(String s) {
            return font.width(Say.t(s));
        }

        @Override
        public float pixel() {
            return 1f / scale;
        }
    };

    private void quad(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
        vertex(x0, y0, 0, u0, v0, argb);
        vertex(x0, y1, 0, u0, v1, argb);
        vertex(x1, y1, 0, u1, v1, argb);
        vertex(x1, y0, 0, u1, v0, argb);
        quads++;
    }

    void flush() {
        if (quads == 0 || batchTex == null) {
            quads = 0;
            verts.clear();
            return;
        }
        int[] t = texture(batchTex);
        verts.flip();
        if (t != null) {
            if (video && soft == null) soft = Program.of(link(vt.vsh(), vt.fsh().replaceAll("\\.a\\s*<\\s*0?\\.1\\b", ".a <= 0.0"), "Position", "UV0", "Color"));
            Program p = video ? soft : plain;
            glUseProgram(p.id);
            glUniformMatrix4fv(p.proj, false, proj.get(new float[16]));
            glUniformMatrix4fv(p.view, false, view.get(new float[16]));
            glUniform4f(p.mod, 1f, 1f, 1f, 1f);
            glUniform1i(p.sampler, 0);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, t[0]);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            glBufferData(GL_ARRAY_BUFFER, (long) MAX_QUADS * 4 * STRIDE, GL_STREAM_DRAW);
            glBufferSubData(GL_ARRAY_BUFFER, 0, verts);
            glDrawElements(GL_TRIANGLES, quads * 6, GL_UNSIGNED_INT, 0);
            glBindVertexArray(0);
        }
        verts.clear();
        quads = 0;
    }

    /** Part of a texture in normalised coordinates. */
    void blit(String key, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
        use(key);
        quad(x0, y0, x1, y1, u0, v0, u1, v1, argb);
    }

    /** {@code GuiGraphics.blit(texture, x, y, u, v, w, h, texW, texH)}: texels counted in a declared texture size (repeats). */
    void blitTex(String key, int x, int y, float u, float v, int w, int h, int texW, int texH, int argb) {
        blit(key, x, y, x + w, y + h, u / texW, v / texH, (u + w) / texW, (v + h) / texH, argb);
    }

    void fill(int x0, int y0, int x1, int y1, int argb) {
        if (x1 < x0) {
            int t = x0;
            x0 = x1;
            x1 = t;
        }
        if (y1 < y0) {
            int t = y0;
            y0 = y1;
            y1 = t;
        }
        whiteTexture();
        blit("antimatter:white", x0, y0, x1, y1, 0, 0, 1, 1, argb);
    }

    private void whiteTexture() {
        if (!textures.containsKey("antimatter:white")) {
            textures.put("antimatter:white", upload(new VanillaTitle.Img(1, 1, new byte[]{-1, -1, -1, -1})));
        }
    }

    /** A GUI sprite ("widget/button") with its .mcmeta scaling, like {@code GuiGraphics.blitSprite}. */
    void sprite(String name, int x, int y, int w, int h) {
        sprite(name, x, y, w, h, 0xFFFFFFFF);
    }

    void sprite(String name, int x, int y, int w, int h, int argb) {
        if (w <= 0 || h <= 0) {
            return;
        }
        if (classic(name, x, y, w, h, argb)) return;
        String key = "textures/gui/sprites/" + name + ".png";
        int[] t = texture(key);
        if (t == null) {
            return;
        }
        JsonObject meta = vt.meta(key);
        JsonObject sc = meta != null && meta.has("gui") && meta.getAsJsonObject("gui").has("scaling")
                ? meta.getAsJsonObject("gui").getAsJsonObject("scaling") : null;
        String type = sc == null ? "stretch" : sc.get("type").getAsString();
        if (type.equals("nine_slice")) {
            int sw = sc.get("width").getAsInt(), sh = sc.get("height").getAsInt();
            int l, tp, r, b;
            JsonElement be = sc.get("border");
            if (be.isJsonPrimitive()) {
                l = tp = r = b = be.getAsInt();
            } else {
                JsonObject bo = be.getAsJsonObject();
                l = bo.get("left").getAsInt();
                tp = bo.get("top").getAsInt();
                r = bo.get("right").getAsInt();
                b = bo.get("bottom").getAsInt();
            }
            if (video && w > sw && h == sh && l + r < sw && VideoTabs.continuousTrack(name)) {
                float u0 = (float) l / sw, u1 = (float) (sw - r) / sw;
                if (l > 0) blit(key, x, y, x + l, y + h, 0, 0, u0, 1, argb);
                blit(key, x + l, y, x + w - r, y + h, u0, 0, u1, 1, argb);
                if (r > 0) blit(key, x + w - r, y, x + w, y + h, u1, 0, 1, 1, argb);
                return;
            }
            nineSlice(key, t, sw, sh, l, tp, r, b, x, y, w, h, argb);
        } else if (type.equals("tile")) {
            int tw = sc.get("width").getAsInt(), th = sc.get("height").getAsInt();
            tiled(key, t, 0, 0, tw, th, tw, th, x, y, w, h, argb);
        } else {
            blit(key, x, y, x + w, y + h, 0, 0, 1, 1, argb);
        }
    }

    /** The button and slider parts share one sheet in this version. Leave the icons to its own files. */
    private boolean classic(String name, int x, int y, int w, int h, int color) {
        String widgets = "textures/gui/widgets.png";
        boolean hot = name.endsWith("_highlighted") || name.endsWith("_focused");
        if (name.startsWith("widget/button") || name.startsWith("widget/slider")) {
            boolean knob = name.contains("handle");
            int row = knob ? 66 : name.startsWith("widget/slider") || name.endsWith("_disabled") ? 46 : hot ? 86 : 66;
            int edge = Math.min(4, w / 2);
            blitTex(widgets, x, y, 0, row, edge, h, 256, 256, color);
            if (w > edge * 2) blit(widgets, x + edge, y, x + w - edge, y + h, edge / 256f, row / 256f, (200 - edge) / 256f, (row + 20) / 256f, color);
            blitTex(widgets, x + w - edge, y, 200 - edge, row, edge, h, 256, 256, color);
        } else if (name.startsWith("icon/language")) {
            blitTex(widgets, x, y, 0, hot ? 126 : 106, w, h, 256, 256, color);
        } else if (name.startsWith("icon/accessibility")) {
            blitTex("textures/gui/accessibility.png", x, y, 0, hot ? 20 : 0, w, h, 32, 64, color);
        } else if (name.startsWith("widget/text_field")) {
            fill(x, y, x + w, y + h, hot ? 0xFFFFFFFF : 0xFFA0A0A0);
            fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF000000);
        } else if (name.startsWith("widget/scroller")) {
            fill(x, y, x + w, y + h, name.endsWith("background") ? 0xFF000000 : 0xFF808080);
            if (!name.endsWith("background")) fill(x, y, x + w - 1, y + h - 1, 0xFFC0C0C0);
        } else if (name.startsWith("widget/checkbox")) {
            blitTex("textures/gui/checkbox.png", x, y, hot ? 20 : 0, name.contains("selected") ? 20 : 0, w, h, 64, 64, color);
        } else if (name.endsWith("/join") || name.endsWith("/join_highlighted")) {
            blitTex(name.contains("world") ? "textures/gui/world_selection.png" : "textures/gui/server_selection.png", x, y, 0, hot ? 32 : 0, w, h, 256, 256, color);
        } else return false;
        return true;
    }

    /** GuiGraphics.blitNineSlicedSprite in 1.20.1: fixed corners, tiled edges and centre (sprite size sw x sh). */
    private void nineSlice(String key, int[] t, int sw, int sh, int l, int tp, int r, int b, int x, int y, int w, int h, int argb) {
        l = Math.min(l, w / 2);
        r = Math.min(r, w / 2);
        tp = Math.min(tp, h / 2);
        b = Math.min(b, h / 2);
        if (w == sw && h == sh) {
            tiled(key, t, 0, 0, sw, sh, sw, sh, x, y, w, h, argb);
            return;
        }
        int cw = sw - l - r, ch = sh - tp - b;
        // corners
        tiled(key, t, 0, 0, l, tp, sw, sh, x, y, l, tp, argb);
        tiled(key, t, sw - r, 0, r, tp, sw, sh, x + w - r, y, r, tp, argb);
        tiled(key, t, 0, sh - b, l, b, sw, sh, x, y + h - b, l, b, argb);
        tiled(key, t, sw - r, sh - b, r, b, sw, sh, x + w - r, y + h - b, r, b, argb);
        // edges
        tiled(key, t, l, 0, cw, tp, sw, sh, x + l, y, w - r - l, tp, argb);
        tiled(key, t, l, sh - b, cw, b, sw, sh, x + l, y + h - b, w - r - l, b, argb);
        tiled(key, t, 0, tp, l, ch, sw, sh, x, y + tp, l, h - b - tp, argb);
        tiled(key, t, sw - r, tp, r, ch, sw, sh, x + w - r, y + tp, r, h - b - tp, argb);
        // centre
        tiled(key, t, l, tp, cw, ch, sw, sh, x + l, y + tp, w - r - l, h - b - tp, argb);
    }

    /** Tiles the source rectangle (in sprite pixels of a sw x sh sprite) over the destination, cropping the last tile. */
    private void tiled(String key, int[] t, int su, int sv, int tw, int th, int sw, int sh, int x, int y, int w, int h, int argb) {
        if (w <= 0 || h <= 0 || tw <= 0 || th <= 0) {
            return;
        }
        float fu = 1f / sw, fv = 1f / sh;
        for (int dx = 0; dx < w; dx += tw) {
            int cw = Math.min(tw, w - dx);
            for (int dy = 0; dy < h; dy += th) {
                int ch = Math.min(th, h - dy);
                blit(key, x + dx, y + dy, x + dx + cw, y + dy + ch, su * fu, sv * fv, (su + cw) * fu, (sv + ch) * fv, argb);
            }
        }
    }

    // ---------------------------------------------------------------- text

    int width(String s) {
        return font.width(s);
    }

    /** Draws text like {@code GuiGraphics.drawString}; returns the x after it. */
    float text(String s, float x, float y, int argb, boolean shadow) {
        if ((argb & 0xFC000000) == 0) {
            argb |= 0xFF000000;
        }
        if (shadow) {
            glyphs(s, x + 1, y + 1, (argb & 0xFF000000) | ((argb & 0xFCFCFC) >> 2));
        }
        return glyphs(s, x, y, argb);
    }

    void splash(String text, int width) {
        flush();
        Matrix4f original = view;
        view = Poses.splash(original.get(new float[16]), width, font.width(text), System.nanoTime() / 1_000_000L);
        centered(text, 0, -8, 0xFFFFFF00);
        flush();
        view = original;
    }

    void centered(String s, int cx, int y, int argb) {
        text(s, cx - font.width(s) / 2, y, argb, true);
    }

    private float glyphs(String s, float x, float y, int argb) {
        return glyphs(s, x, y, 1, argb);
    }

    private float glyphs(String s, float x, float y, float k, int argb) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            NavFont.Glyph g = font.glyph(cp);
            if (g != null && !g.empty()) {
                int[] t = texture(g.sheet());
                if (t != null) {
                    float top = y + (7 - g.ascent()) * k;
                    float w = g.cw() * g.scale() * k, h = g.height() * k;
                    blit(g.sheet(), x, top, x + w, top + h, (float) g.u() / t[1], (float) g.v() / t[2],
                            (float) (g.u() + g.cw()) / t[1], (float) (g.v() + g.ch()) / t[2], argb);
                }
            }
            x += font.advance(cp) * k;
        }
        return x;
    }

    /** The game's scrolling label: centred when it fits, else sliding back and forth inside the box. */
    void scrollingText(String s, int minX, int minY, int maxX, int maxY, int argb) {
        scrollingText(s, (minX + maxX) / 2, minX, minY, maxX, maxY, argb);
    }

    /** The same with the centre given (AbstractWidget.renderScrollingString with centerX: icon buttons). */
    void scrollingText(String s, int centerX, int minX, int minY, int maxX, int maxY, int argb) {
        int w = font.width(s);
        int ty = (minY + maxY - 9) / 2 + 1;
        int room = maxX - minX;
        if (w > room) {
            int over = w - room;
            double t = System.nanoTime() / 1e9;
            double period = Math.max(over * 0.5, 3.0);
            double f = Math.sin(Math.PI / 2 * Math.cos(Math.PI * 2 * t / period)) / 2.0 + 0.5;
            double off = f * over;
            scissor(minX, minY, maxX, maxY);
            text(s, minX - (int) off, ty, argb, true);
            noScissor();
        } else {
            int cx = Math.max(minX + w / 2, Math.min(centerX, maxX - w / 2));
            centered(s, cx, ty, argb);
        }
    }

    // ---------------------------------------------------------------- scissor

    void scissor(int x0, int y0, int x1, int y1) {
        flush();
        glEnable(GL_SCISSOR_TEST);
        int sx = x0 * scale, sy = fbH - y1 * scale;
        glScissor(sx, Math.max(0, sy), Math.max(0, (x1 - x0) * scale), Math.max(0, (y1 - y0) * scale));
        scissorOn = true;
    }

    void noScissor() {
        flush();
        glDisable(GL_SCISSOR_TEST);
        scissorOn = false;
    }

    // ---------------------------------------------------------------- background

    /**
     * The title's menu background: panorama (yaw in degrees, the game's spin) and its overlay, blurred by the box blur
     * post chain at {@code radius} (menu background blurriness; under 1 no blur), then the tiled menu background.
     */
    void background(float yaw, int radius) {
        flush();
        boolean blur = blurProg != 0 && radius >= 1;
        int into = blur ? blurTarget() : target;
        glBindFramebuffer(GL_FRAMEBUFFER, into);
        glViewport(0, 0, fbW, fbH);
        glClearColor(0f, 0f, 0f, 1f);
        glClear(GL_COLOR_BUFFER_BIT);
        panorama(yaw);
        blit("textures/gui/title/background/panorama_overlay.png", 0, 0, guiW, guiH, 0, 0, 1, 1, 0xFFFFFFFF);
        flush();
        if (blur) {
            float[][] passes = {{1, 0, 1f}, {0, 1, 1f}, {1, 0, 0.5f}, {0, 1, 0.5f}, {1, 0, 0.25f}, {0, 1, 0.25f}};
            glUseProgram(blurProg);
            glDisable(GL_BLEND);
            glBindVertexArray(blurVao);
            glBindBuffer(GL_ARRAY_BUFFER, blurVbo);
            FloatBuffer v = BufferUtils.createFloatBuffer(12);
            v.put(new float[]{0, 0, 500, fbW, 0, 500, fbW, fbH, 500, 0, fbH, 500}).flip();
            glBufferSubData(GL_ARRAY_BUFFER, 0, v);
            glUniformMatrix4fv(bProj, false, new Matrix4f().setOrtho(0, fbW, 0, fbH, 0.1f, 1000f).get(new float[16]));
            glUniform2f(bIn, fbW, fbH);
            glUniform2f(bOut, fbW, fbH);
            glUniform1f(bRadius, radius);
            glUniform1i(bSampler, 0);
            glActiveTexture(GL_TEXTURE0);
            for (int i = 0; i < passes.length; i++) {
                boolean toB = i % 2 == 0;
                glBindFramebuffer(GL_FRAMEBUFFER, toB ? fboB : fboA);
                glBindTexture(GL_TEXTURE_2D, toB ? texA : texB);
                glUniform2f(bDir, passes[i][0], passes[i][1]);
                glUniform1f(bMul, passes[i][2]);
                glDrawArrays(GL_TRIANGLE_FAN, 0, 4);
            }
            glBindVertexArray(0);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, fboA);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, target);
            glBlitFramebuffer(0, 0, fbW, fbH, 0, 0, fbW, fbH, GL_COLOR_BUFFER_BIT, GL_NEAREST);
            bindTarget();
            guiState();
        }
        blitTex("textures/gui/menu_background.png", 0, 0, 0, 0, guiW, guiH, 32, 32, 0xFFFFFFFF);
    }

    private int blurTarget() {
        if (fboA == 0 || blurW != fbW || blurH != fbH) {
            deleteBlur();
            int[] a = rt(fbW, fbH), b = rt(fbW, fbH);
            fboA = a[0];
            texA = a[1];
            fboB = b[0];
            texB = b[1];
            blurW = fbW;
            blurH = fbH;
        }
        return fboA;
    }

    private static int[] rt(int w, int h) {
        int tex = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, tex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        int fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
        return new int[]{fbo, tex};
    }

    private void deleteBlur() {
        if (fboA != 0) {
            glDeleteFramebuffers(fboA);
            glDeleteFramebuffers(fboB);
            glDeleteTextures(texA);
            glDeleteTextures(texB);
            fboA = fboB = texA = texB = 0;
        }
    }

    /** CubeMap.render: four passes of the six faces, each fainter, alpha written only by the first. */
    private void panorama(float yaw) {
        Matrix4f pp = new Matrix4f().setPerspective(1.4835298F, (float) fbW / (float) fbH, 0.05F, 10.0F);
        float[][][] faces = {
                {{-1, -1, 1}, {-1, 1, 1}, {1, 1, 1}, {1, -1, 1}},
                {{1, -1, 1}, {1, 1, 1}, {1, 1, -1}, {1, -1, -1}},
                {{1, -1, -1}, {1, 1, -1}, {-1, 1, -1}, {-1, -1, -1}},
                {{-1, -1, -1}, {-1, 1, -1}, {-1, 1, 1}, {-1, -1, 1}},
                {{-1, -1, -1}, {-1, -1, 1}, {1, -1, 1}, {1, -1, -1}},
                {{-1, 1, 1}, {-1, 1, -1}, {1, 1, -1}, {1, 1, 1}}};
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        Matrix4f savedProj = proj, savedView = view;
        proj = pp;
        for (int j = 0; j < 4; j++) {
            int alpha = 255 / (j + 1);
            view = Poses.panorama(j, 10f, yaw);
            glColorMask(true, true, true, j == 0);
            for (int k = 0; k < 6; k++) {
                use("textures/gui/title/background/panorama_" + k + ".png");
                for (int v = 0; v < 4; v++) {
                    vertex(faces[k][v][0], faces[k][v][1], faces[k][v][2], uv[v][0], uv[v][1], (alpha << 24) | 0xFFFFFF);
                }
                quads++;
                flush();
            }
        }
        glColorMask(true, true, true, true);
        proj = savedProj;
        view = savedView;
    }

    void delete() {
        for (int[] t : textures.values()) {
            if (t[0] != 0) {
                glDeleteTextures(t[0]);
            }
        }
        textures.clear();
        deleteBlur();
        glDeleteProgram(plain.id);
        if (soft != null) glDeleteProgram(soft.id);
        glDeleteBuffers(vbo);
        glDeleteBuffers(ebo);
        glDeleteVertexArrays(vao);
        if (blurProg != 0) {
            glDeleteProgram(blurProg);
            glDeleteBuffers(blurVbo);
            glDeleteVertexArrays(blurVao);
        }
    }

    static int argb(int a, int rgb) {
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    static ByteOrder order() {
        return ByteOrder.nativeOrder();
    }
}
