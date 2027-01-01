package ee.vance.antimatter.early;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A recorded home screen: every GL draw the real title screen made, with the shader sources, uniforms, state, vertex
 * data and textures it used, for the plain frame and for each button hovered. Replayed by {@link Replayer} before the
 * game exists. Nothing in here is Minecraft code; it is what the GPU was told to do.
 */
public final class Scene {
    static final int MAGIC = 0x414D4948; // AMIH
    static final int VERSION = 5;

    public static final int OP_CLEAR = 0;
    public static final int OP_DRAW = 1;
    public static final int OP_BLIT = 2;
    public static final int TAG_NONE = 0;
    public static final int TAG_PANORAMA = 1;
    public static final int TAG_SPLASH = 2;
    /**
     * NeoForge's update mark on the Mods button: it blinks with the wall clock (800 ms per look). Such ops come in two
     * looks, {@link Op#panoPass} 0 and 1, and the replay draws the one the game's own clock picks now.
     */
    public static final int TAG_BLINK = 3;
    /** The title's logo and edition draws (the extras carry the game's own, which replace a vanilla-style title's). */
    public static final int TAG_LOGO = 4;
    /** A title extra widget's draws; {@link Op#panoPass} is the widget's index in the extras' widget list. */
    public static final int TAG_WIDGET = 5;

    /** Which look of a {@link #TAG_BLINK} draw the game shows at this wall clock time (ModsButton's own formula). */
    public static int blinkPhase(long wallMillis) {
        return (int) ((wallMillis / 800L) & 1L);
    }

    public static final int SPLASH_NORMAL = 0;
    public static final int SPLASH_CHRISTMAS = 1;
    public static final int SPLASH_NEW_YEAR = 2;
    public static final int SPLASH_HALLOWEEN = 3;
    public static final int SPLASH_USER = 4;
    public static final int SPLASH_CURRENT = 5;

    /** Built from the game's own assets for a first launch (not a recording): never proven, handed over at once. */
    public transient boolean synthetic;
    /** Synthetic scenes: the mod count the branding line was drawn with. */
    public transient int label;
    /** Synthetic scenes: the language version of the early menus the labels were drawn in. */
    public transient int langVersion;
    /** Synthetic scenes from a FancyMenu layout: the layout files it came from (log and hand-over report). */
    public transient String fancy;
    /**
     * Loading screens (a Drippy Loading Screen layout): the progress bar's box in GUI pixels (x0, y0, x1, y1), drawn
     * like vanilla's loading bar instead of the thin bottom line; null for title screens.
     */
    public transient int[] loadBar;
    /** Synthetic scenes: areas (GUI pixels x0, y0, x1, y1) of animated images, left out of the faithfulness check. */
    public transient java.util.List<int[]> animated = new java.util.ArrayList<>();
    public transient int loadBarColor = 0xFFFFFFFF;

    // Environment the recording is valid for.
    public String fingerprint = "";
    public String glRenderer = "";
    public String recordDate = "";
    public String screenClass = "";
    public int fbW, fbH, winW, winH, guiW, guiH;
    public double guiScale;
    public float panoramaSpeed = 1f;
    public float pitch = 10f;
    public int barRows;

    public final List<Widget> widgets = new ArrayList<>();
    public final List<Program> programs = new ArrayList<>();
    public final List<Texture> textures = new ArrayList<>();
    /** Offscreen framebuffers the screen drew into (target 1..n of an op; target 0 is the frame itself). */
    public final List<Fbo> fbos = new ArrayList<>();
    /** Textures that are the frame's own colour and depth attachments (drawn by the replay, never stored), or -1. */
    public int mainColorTex = -1, mainDepthTex = -1;
    /** frames[0] is the plain screen, frames[1 + i] the screen with widget i hovered. */
    public final List<List<Op>> frames = new ArrayList<>();
    public final List<Splash> splashes = new ArrayList<>();
    /** Splash placement: the pose before the splash, the screen width and the text colour the screen passed. */
    public float[] splashBase = new float[16];
    public int splashScreenW;
    public int splashColor;

    public static final class Widget {
        public int x, y, w, h;
        public boolean quit;
        public String label = "";
        /**
         * What the button opens in the early menus: "singleplayer", "multiplayer", "options", "language", "quit", or
         * null (a click queued for the real button at the hand-over). Recordings take it from the real button's
         * vanilla text key before a menu mod relabels it; custom title renders set it for their buttons.
         */
        public String action;
        /**
         * Title extras only: the file name in mods/ of the mod that added this widget (empty: NeoForge's own). The
         * extras are shown only while every such file is still there.
         */
        public String owner = "";
        /**
         * Title extras only: where the widget sits for any screen size, learned by laying the real title out at a second
         * size: x = (screen width * ax / 4) + bx, y = (screen height * ay / 4) + by, integer division like the game's
         * {@code width / 2}. -1: not learned (the widget is shown only at the size it was recorded at).
         */
        public int ax = -1, ay = -1, bx, by;
        /** Not stored: the mod this widget came from is not installed now (it is left out). */
        public transient boolean gone;
        /** Not stored: the FancyMenu or vanilla widget identifier (for example mc_titlescreen_options_button), or empty. */
        public transient String id = "";
        /** Not stored: what a FancyMenu button does in full (join_last_world, open:..., link:...), for logs. */
        public transient String detail = "";
        /** Not stored: the real button shows a tooltip on hover (the early render does not draw it). */
        public transient boolean tooltip;
    }

    public static final class Program {
        public String[] attribNames = new String[0];
        public int[] attribLocs = new int[0];
        public int[] shaderTypes = new int[0];
        public String[] sources = new String[0];
    }

    public static final class Texture {
        public int w, h, internalFormat;
        /** A render target: no stored pixels, the replay draws into it before sampling it. */
        public boolean renderTarget;
        public int[] lw = new int[0], lh = new int[0];
        /** RGBA8 rows per mip level; deflated on disk, inflated on load. */
        public byte[][] levels = new byte[0][];
        transient byte[][] packed;
    }

    public static final class Fbo {
        public int w, h;
        /** Colour and depth attachments as texture indices (render targets), or -1. */
        public int color = -1, depth = -1;
        /** Depth renderbuffer internal format, 0 when none. */
        public int depthRenderbuffer;
    }

    public static final class Uniform {
        public String name;
        public int type;
        public float[] f;
        public int[] i;
    }

    public static final class Tex {
        public int unit, texture, minFilter, magFilter, wrapS, wrapT;
    }

    public static final class Attrib {
        public int index, size, type, stride, buffer;
        public boolean normalized, integer;
        public long offset;
    }

    public static final class Op {
        /** A copy with its program and texture indices moved (title extras appended to another scene). */
        Op moved(int progOff, int texOff, int fboOff) {
            Op c = new Op();
            c.type = type;
            c.target = target == 0 ? 0 : target + fboOff;
            c.blitSource = type != OP_BLIT || blitSource == 0 ? blitSource : blitSource + fboOff;
            c.blitMask = blitMask;
            c.blitFilter = blitFilter;
            c.blitSrc = blitSrc;
            c.blitDst = blitDst;
            c.viewport = viewport;
            c.scissor = scissor;
            c.scissorBox = scissorBox;
            c.colorMask = colorMask;
            c.depthMask = depthMask;
            c.clearMask = clearMask;
            c.clearColor = clearColor;
            c.clearDepth = clearDepth;
            c.program = program + progOff;
            c.tag = tag;
            c.panoPass = panoPass;
            c.uniforms = uniforms;
            c.tex = new Tex[tex.length];
            for (int i = 0; i < tex.length; i++) {
                Tex t = new Tex();
                t.unit = tex[i].unit;
                t.texture = tex[i].texture < 0 ? tex[i].texture : tex[i].texture + texOff;
                t.minFilter = tex[i].minFilter;
                t.magFilter = tex[i].magFilter;
                t.wrapS = tex[i].wrapS;
                t.wrapT = tex[i].wrapT;
                c.tex[i] = t;
            }
            c.blend = blend;
            c.srcRGB = srcRGB;
            c.dstRGB = dstRGB;
            c.srcA = srcA;
            c.dstA = dstA;
            c.eqRGB = eqRGB;
            c.eqA = eqA;
            c.depthTest = depthTest;
            c.depthFunc = depthFunc;
            c.cull = cull;
            c.cullMode = cullMode;
            c.frontFace = frontFace;
            c.logicOp = logicOp;
            c.logicOpMode = logicOpMode;
            c.polyFill = polyFill;
            c.polyFactor = polyFactor;
            c.polyUnits = polyUnits;
            c.attribs = attribs;
            c.buffers = buffers;
            c.mode = mode;
            c.count = count;
            c.indexType = indexType;
            c.indices = indices;
            c.local = local;
            c.posAttrib = posAttrib;
            return c;
        }

        public int type;
        public int target;
        // blit
        public int blitSource, blitMask, blitFilter;
        public int[] blitSrc = new int[4], blitDst = new int[4];
        public int[] viewport = new int[4];
        public boolean scissor;
        public int[] scissorBox = new int[4];
        public boolean[] colorMask = {true, true, true, true};
        public boolean depthMask = true;
        // clear
        public int clearMask;
        public float[] clearColor = new float[4];
        public double clearDepth = 1;
        // draw
        public int program, tag, panoPass;
        public Uniform[] uniforms = new Uniform[0];
        public Tex[] tex = new Tex[0];
        public boolean blend;
        public int srcRGB, dstRGB, srcA, dstA, eqRGB, eqA;
        public boolean depthTest;
        public int depthFunc;
        public boolean cull;
        public int cullMode, frontFace;
        public boolean logicOp;
        public int logicOpMode;
        public boolean polyFill;
        public float polyFactor, polyUnits;
        public Attrib[] attribs = new Attrib[0];
        public byte[][] buffers = new byte[0][];
        public int mode, count, indexType;
        public byte[] indices = new byte[0];
        /** Splash text only: glyph positions before the pose (x, y, z per vertex; z 0 = shadow, else main text). */
        public float[] local;
        /** Splash text only: which attribute holds the position. */
        public int posAttrib = -1;
        /** Synthetic animated images only: the texture of each frame and when each frame ends (ms, cumulative). */
        public transient int[] animTex, animEnd;
        /** Synthetic only: vertices written again every frame (a player model that follows the mouse), buffer 0. */
        public transient Dynamic dynamic;
    }

    /** Fills an op's vertex buffer for this frame (same size and layout as the op's buffer 0). */
    public interface Dynamic {
        void fill(float mouseGuiX, float mouseGuiY, long millis, java.nio.ByteBuffer vertices);
    }

    public static final class Splash {
        public int kind;
        public String text = "";
        public int fontWidth;
        public final List<Op> ops = new ArrayList<>();
    }

    // ---------------------------------------------------------------- title extras

    /**
     * Adds what mods put on the real title (their buttons and icons, NeoForge's update mark, the game's own logo and
     * splash draws) to a vanilla-style title, for whatever window and GUI scale that title is laid out for. The draws are
     * in GUI units, so they are drawn with this layout's projection and moved by where each part belongs here: a mod's
     * widget by its learned anchor ({@link Widget#ax}), the update mark with the Mods button, the logo with the screen's
     * centre; the splash line is posed for this screen width every frame anyway. A widget whose anchor is not known is
     * shown only at the GUI size it was recorded at. The extras' ops are copied, so the same extras go onto every relayout.
     */
    public static String addExtras(Scene base, Scene extras) {
        int progOff = base.programs.size(), texOff = base.textures.size(), fboOff = base.fbos.size();
        base.programs.addAll(extras.programs);
        base.textures.addAll(extras.textures);
        for (Fbo f : extras.fbos) {
            // Offscreen targets the extras draw through: their attachments are render target textures of the extras.
            Fbo c = new Fbo();
            c.w = f.w;
            c.h = f.h;
            c.color = f.color < 0 ? -1 : f.color + texOff;
            c.depth = f.depth < 0 ? -1 : f.depth + texOff;
            c.depthRenderbuffer = f.depthRenderbuffer;
            base.fbos.add(c);
        }
        Placement at = new Placement(base, extras);
        if (!extras.splashes.isEmpty()) {
            // The splash lines as the game's font drew them, posed every frame for this screen's width.
            base.splashes.clear();
            for (Splash sp : extras.splashes) {
                Splash c = new Splash();
                c.kind = sp.kind;
                c.text = sp.text;
                c.fontWidth = sp.fontWidth;
                for (Op o : sp.ops) {
                    c.ops.add(at.place(o.moved(progOff, texOff, fboOff), 0, 0));
                }
                base.splashes.add(c);
            }
            base.splashBase = extras.splashBase.clone();
            base.splashColor = extras.splashColor;
        }
        List<Op> logo = at.all(only(extras.frames.get(0), true), progOff, texOff, fboOff);
        List<Op> plain = new ArrayList<>(base.frames.get(0));
        List<Op> extraPlain = at.all(only(extras.frames.get(0), false), progOff, texOff, fboOff);
        for (List<Op> f : base.frames) {
            insert(f, extraPlain, logo);
        }
        int shown = 0;
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < extras.widgets.size(); i++) {
            int[] d = at.widget(i);
            if (d == null) {
                Widget w0 = extras.widgets.get(i);
                missing.add((w0.label.isEmpty() ? "icon button" : "'" + w0.label + "'") + " (" + w0.owner + "): "
                        + (w0.gone ? "its mod is not installed now" : "recorded at GUI " + extras.guiW + "x" + extras.guiH
                        + " without a learned anchor, this window's GUI is " + base.guiW + "x" + base.guiH));
                continue;
            }
            Widget w0 = extras.widgets.get(i);
            Widget w = new Widget();
            w.x = w0.x + d[0];
            w.y = w0.y + d[1];
            w.w = w0.w;
            w.h = w0.h;
            w.label = w0.label;
            w.quit = w0.quit;
            w.action = w0.action;
            w.owner = w0.owner;
            base.widgets.add(w);
            List<Op> f = new ArrayList<>(plain);
            insert(f, at.all(only(extras.frames.get(Math.min(1 + i, extras.frames.size() - 1)), false), progOff, texOff, fboOff), logo);
            base.frames.add(f);
            shown++;
        }
        base.extras = shown;
        return shown + " of " + extras.widgets.size() + " mod widgets placed" + (missing.isEmpty() ? "" : ", missing " + String.join("; ", missing));
    }

    /** The integer quarter of a screen size, the way layouts write it (width / 2 is 2 quarters). */
    public static int quarter(int size, int quarters) {
        return size * quarters / 4;
    }

    /** Where the extras' draws go in another layout, and with which projection. */
    private static final class Placement {
        final Scene base, ex;
        final float[] proj;
        final boolean sameGui;

        Placement(Scene base, Scene ex) {
            this.base = base;
            this.ex = ex;
            this.proj = new float[16];
            new org.joml.Matrix4f().setOrtho(0.0F, (float) (base.fbW / base.guiScale), (float) (base.fbH / base.guiScale), 0.0F, 1000.0F, 21000.0F)
                    .get(proj);
            this.sameGui = base.guiW == ex.guiW && base.guiH == ex.guiH;
        }

        /** The move of extras widget {@code i} in GUI units, or null when it cannot be placed in this layout. */
        int[] widget(int i) {
            if (i < 0 || i >= ex.widgets.size()) {
                return null;
            }
            Widget w = ex.widgets.get(i);
            if (w.gone) {
                return null;
            }
            if (w.ax >= 0 && w.ay >= 0) {
                return new int[]{quarter(base.guiW, w.ax) + w.bx - w.x, quarter(base.guiH, w.ay) + w.by - w.y};
            }
            return sameGui ? new int[]{0, 0} : null;
        }

        /** Every op of a list placed for this layout; ops that cannot be placed are left out. */
        List<Op> all(List<Op> ops, int progOff, int texOff, int fboOff) {
            List<Op> out = new ArrayList<>(ops.size());
            for (Op o : ops) {
                int[] d;
                if (o.target != 0) {
                    d = new int[]{0, 0}; // drawn into an offscreen target of its own: not moved
                } else if (o.tag == TAG_WIDGET) {
                    d = widget(o.panoPass);
                } else if (o.tag == TAG_BLINK) {
                    // NeoForge's Mods button: width / 2 - 100, height / 4 + 32 + 72.
                    d = new int[]{quarter(base.guiW, 2) - quarter(ex.guiW, 2), quarter(base.guiH, 1) - quarter(ex.guiH, 1)};
                } else if (o.tag == TAG_LOGO) {
                    // LogoRenderer: width / 2 - 128 (and - 64 for the edition), at a fixed height.
                    d = new int[]{quarter(base.guiW, 2) - quarter(ex.guiW, 2), 0};
                } else {
                    d = sameGui ? new int[]{0, 0} : null;
                }
                if (d == null) {
                    continue;
                }
                Op c = o.moved(progOff, texOff, fboOff);
                out.add(o.target != 0 ? c : place(c, d[0], d[1]));
            }
            return out;
        }

        /**
         * The op drawn with this layout's GUI projection and moved by (dx, dy) GUI units (the model view matrix gets the
         * move: GUI draws carry their vertices in GUI units), its viewport the whole frame, a scissor box moved and
         * scaled the same way.
         */
        Op place(Op c, int dx, int dy) {
            if (c.type != OP_DRAW || c.target != 0) {
                return c;
            }
            Uniform[] us = new Uniform[c.uniforms.length];
            for (int i = 0; i < us.length; i++) {
                Uniform u = c.uniforms[i];
                if (u.f != null && u.f.length == 16 && (u.name.equals("ProjMat") || u.name.equals("ModelViewMat"))) {
                    Uniform n = new Uniform();
                    n.name = u.name;
                    n.type = u.type;
                    n.f = u.name.equals("ProjMat") ? proj.clone() : u.f.clone();
                    if (u.name.equals("ModelViewMat")) {
                        n.f[12] += dx * n.f[15];
                        n.f[13] += dy * n.f[15];
                    }
                    us[i] = n;
                } else {
                    us[i] = u;
                }
            }
            c.uniforms = us;
            c.viewport = new int[]{0, 0, base.fbW, base.fbH};
            if (c.scissor) {
                double os = ex.guiScale, ns = base.guiScale;
                int[] b = c.scissorBox;
                double gx = b[0] / os, gw = b[2] / os, gh = b[3] / os, gyTop = (ex.fbH - (b[1] + b[3])) / os;
                int x0 = (int) ((gx + dx) * ns), y0 = (int) ((gyTop + dy) * ns), w = (int) (gw * ns), h = (int) (gh * ns);
                c.scissorBox = new int[]{x0, base.fbH - (y0 + h), w, h};
            }
            return c;
        }
    }

    /**
     * Cuts big textures down to the part the draws sample (a title that draws one item icon samples a few texels of a
     * 4096 x 2048 block atlas): for a texture read through Sampler0 at the UV0 attribute by every draw that binds it,
     * without mipmaps and with every UV inside 0..1, the used texel box plus one texel all round is kept and the UVs are
     * moved onto it. Returns how many textures were cut. The caller's self-test (replay against the real pixels) decides
     * whether the cut scene is kept, so a shader that reads its texture some other way only costs the cut.
     */
    public static int cropTextures(Scene s) {
        List<List<Op>> lists = new ArrayList<>(s.frames);
        for (Splash sp : s.splashes) {
            lists.add(sp.ops);
        }
        int cut = 0;
        for (int ti = 0; ti < s.textures.size(); ti++) {
            Texture t = s.textures.get(ti);
            if (t.renderTarget || t.levels.length != 1 || (long) t.w * t.h < 512L * 512L || ti == s.mainColorTex || ti == s.mainDepthTex) {
                continue;
            }
            final int tex = ti;
            List<Op> users = new ArrayList<>();
            List<Attrib> uvs = new ArrayList<>();
            boolean ok = true;
            float umin = Float.MAX_VALUE, vmin = Float.MAX_VALUE, umax = -Float.MAX_VALUE, vmax = -Float.MAX_VALUE;
            for (List<Op> ops : lists) {
                for (Op o : ops) {
                    if (o.type != OP_DRAW || java.util.Arrays.stream(o.tex).noneMatch(x -> x.texture == tex)) {
                        continue;
                    }
                    Attrib uv = samplerZeroUv(s, o, ti);
                    if (uv == null || o.animTex != null || o.dynamic != null) {
                        ok = false;
                        break;
                    }
                    java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(o.buffers[uv.buffer]).order(java.nio.ByteOrder.nativeOrder());
                    int n = (int) ((b.capacity() - uv.offset - 8) / uv.stride) + 1;
                    for (int v = 0; v < n; v++) {
                        int at = (int) uv.offset + v * uv.stride;
                        float u = b.getFloat(at), w = b.getFloat(at + 4);
                        umin = Math.min(umin, u);
                        umax = Math.max(umax, u);
                        vmin = Math.min(vmin, w);
                        vmax = Math.max(vmax, w);
                    }
                    if (!users.contains(o)) {
                        users.add(o);
                        uvs.add(uv);
                    }
                }
                if (!ok) {
                    break;
                }
            }
            if (!ok || users.isEmpty() || umin < 0 || vmin < 0 || umax > 1 || vmax > 1) {
                continue;
            }
            int x0 = Math.max(0, (int) Math.floor(umin * t.w) - 1), x1 = Math.min(t.w, (int) Math.ceil(umax * t.w) + 1);
            int y0 = Math.max(0, (int) Math.floor(vmin * t.h) - 1), y1 = Math.min(t.h, (int) Math.ceil(vmax * t.h) + 1);
            int cw = x1 - x0, ch = y1 - y0;
            if (cw <= 0 || ch <= 0 || (long) cw * ch * 4 > (long) t.w * t.h) {
                continue;
            }
            byte[] src = t.levels[0], dst = new byte[cw * ch * 4];
            for (int y = 0; y < ch; y++) {
                System.arraycopy(src, ((y0 + y) * t.w + x0) * 4, dst, y * cw * 4, cw * 4);
            }
            for (int k = 0; k < users.size(); k++) {
                Op o = users.get(k);
                Attrib uv = uvs.get(k);
                byte[] copy = o.buffers[uv.buffer].clone();
                java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(copy).order(java.nio.ByteOrder.nativeOrder());
                int n = (int) ((b.capacity() - uv.offset - 8) / uv.stride) + 1;
                for (int v = 0; v < n; v++) {
                    int at = (int) uv.offset + v * uv.stride;
                    b.putFloat(at, (float) (((double) b.getFloat(at) * t.w - x0) / cw));
                    b.putFloat(at + 4, (float) (((double) b.getFloat(at + 4) * t.h - y0) / ch));
                }
                o.buffers[uv.buffer] = copy;
            }
            t.w = cw;
            t.h = ch;
            t.lw = new int[]{cw};
            t.lh = new int[]{ch};
            t.levels = new byte[][]{dst};
            cut++;
        }
        return cut;
    }

    /**
     * The UV0 attribute (two floats) when the op samples texture {@code ti} only through Sampler0 (vanilla's shaders
     * read Sampler0 at UV0), else null.
     */
    private static Attrib samplerZeroUv(Scene s, Op o, int ti) {
        int unit = -1;
        for (Uniform u : o.uniforms) {
            if (u.name.equals("Sampler0") && u.i != null && u.i.length > 0) {
                unit = u.i[0];
            }
        }
        for (Tex x : o.tex) {
            if (x.texture == ti && x.unit != unit) {
                return null;
            }
        }
        Program p = s.programs.get(o.program);
        int loc = -1;
        for (int i = 0; i < p.attribNames.length; i++) {
            if (p.attribNames[i].equals("UV0")) {
                loc = p.attribLocs[i];
            }
        }
        for (Attrib a : o.attribs) {
            if (a.index == loc && a.size == 2 && a.type == 0x1406 && !a.integer) {
                return a;
            }
        }
        return null;
    }

    /** How many widgets at the end of {@link #widgets} came from the title extras (synthetic scenes). */
    public transient int extras;

    /**
     * Puts the extras into one frame where TitleScreen.render draws them: the mod widgets with the other widgets, before
     * the logo; the game's own logo draws (exact vertices, filtering, blending) in place of the rebuilt ones. The splash
     * line and the branding come after, as in the game (a splash line crossing a button is drawn over it).
     */
    private static void insert(List<Op> frame, List<Op> widgets, List<Op> logo) {
        int at = frame.size();
        for (int i = 0; i < frame.size(); i++) {
            if (frame.get(i).tag == TAG_LOGO) {
                at = i;
                break;
            }
        }
        if (!logo.isEmpty()) {
            frame.removeIf(o -> o.tag == TAG_LOGO);
        }
        List<Op> ins = new ArrayList<>(widgets);
        ins.addAll(logo);
        frame.addAll(Math.min(at, frame.size()), ins);
    }

    /** The logo draws ({@code logo}) or everything else of an extras frame. */
    private static List<Op> only(List<Op> ops, boolean logo) {
        List<Op> out = new ArrayList<>();
        for (Op o : ops) {
            if ((o.tag == TAG_LOGO) == logo) {
                out.add(o);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- writing

    public void write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (OutputStream os = Files.newOutputStream(tmp); DataOutputStream out = new DataOutputStream(new BufferedOutputStream(os, 1 << 16))) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeUTF(fingerprint);
            out.writeUTF(glRenderer);
            out.writeUTF(recordDate);
            out.writeUTF(screenClass);
            out.writeInt(fbW);
            out.writeInt(fbH);
            out.writeInt(winW);
            out.writeInt(winH);
            out.writeInt(guiW);
            out.writeInt(guiH);
            out.writeDouble(guiScale);
            out.writeFloat(panoramaSpeed);
            out.writeFloat(pitch);
            out.writeInt(barRows);
            out.writeInt(widgets.size());
            for (Widget w : widgets) {
                out.writeInt(w.x);
                out.writeInt(w.y);
                out.writeInt(w.w);
                out.writeInt(w.h);
                out.writeBoolean(w.quit);
                out.writeUTF(w.label);
                out.writeUTF(w.action == null ? "" : w.action);
                out.writeUTF(w.owner == null ? "" : w.owner);
                out.writeInt(w.ax);
                out.writeInt(w.ay);
                out.writeInt(w.bx);
                out.writeInt(w.by);
            }
            out.writeInt(programs.size());
            for (Program p : programs) {
                out.writeInt(p.attribNames.length);
                for (int i = 0; i < p.attribNames.length; i++) {
                    out.writeUTF(p.attribNames[i]);
                    out.writeInt(p.attribLocs[i]);
                }
                out.writeInt(p.sources.length);
                for (int i = 0; i < p.sources.length; i++) {
                    out.writeInt(p.shaderTypes[i]);
                    writeBytes(out, p.sources[i].getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            }
            out.writeInt(frames.size());
            for (List<Op> f : frames) {
                writeOps(out, f);
            }
            out.writeInt(splashes.size());
            for (Splash s : splashes) {
                out.writeInt(s.kind);
                out.writeUTF(s.text);
                out.writeInt(s.fontWidth);
                writeOps(out, s.ops);
            }
            for (float v : splashBase) {
                out.writeFloat(v);
            }
            out.writeInt(splashScreenW);
            out.writeInt(splashColor);
            out.writeInt(mainColorTex);
            out.writeInt(mainDepthTex);
            out.writeInt(fbos.size());
            for (Fbo f : fbos) {
                out.writeInt(f.w);
                out.writeInt(f.h);
                out.writeInt(f.color);
                out.writeInt(f.depth);
                out.writeInt(f.depthRenderbuffer);
            }
            // Textures last: they are most of the bytes, deflated one by one so loading can inflate them in parallel.
            out.writeInt(textures.size());
            for (Texture t : textures) {
                out.writeInt(t.w);
                out.writeInt(t.h);
                out.writeInt(t.internalFormat);
                out.writeBoolean(t.renderTarget);
                out.writeInt(t.levels.length);
                for (int l = 0; l < t.levels.length; l++) {
                    out.writeInt(t.lw[l]);
                    out.writeInt(t.lh[l]);
                    out.writeInt(t.levels[l].length);
                    writeBytes(out, deflate(t.levels[l]));
                }
            }
            out.writeInt(MAGIC);
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static void writeOps(DataOutputStream out, List<Op> ops) throws IOException {
        out.writeInt(ops.size());
        for (Op o : ops) {
            out.writeInt(o.type);
            out.writeInt(o.target);
            for (int v : o.viewport) {
                out.writeInt(v);
            }
            out.writeBoolean(o.scissor);
            for (int v : o.scissorBox) {
                out.writeInt(v);
            }
            for (boolean b : o.colorMask) {
                out.writeBoolean(b);
            }
            out.writeBoolean(o.depthMask);
            if (o.type == OP_BLIT) {
                out.writeInt(o.blitSource);
                out.writeInt(o.blitMask);
                out.writeInt(o.blitFilter);
                for (int v : o.blitSrc) {
                    out.writeInt(v);
                }
                for (int v : o.blitDst) {
                    out.writeInt(v);
                }
                continue;
            }
            if (o.type == OP_CLEAR) {
                out.writeInt(o.clearMask);
                for (float v : o.clearColor) {
                    out.writeFloat(v);
                }
                out.writeDouble(o.clearDepth);
                continue;
            }
            out.writeInt(o.program);
            out.writeInt(o.tag);
            out.writeInt(o.panoPass);
            out.writeInt(o.uniforms.length);
            for (Uniform u : o.uniforms) {
                out.writeUTF(u.name);
                out.writeInt(u.type);
                out.writeBoolean(u.f != null);
                if (u.f != null) {
                    out.writeInt(u.f.length);
                    for (float v : u.f) {
                        out.writeFloat(v);
                    }
                } else {
                    out.writeInt(u.i.length);
                    for (int v : u.i) {
                        out.writeInt(v);
                    }
                }
            }
            out.writeInt(o.tex.length);
            for (Tex t : o.tex) {
                out.writeInt(t.unit);
                out.writeInt(t.texture);
                out.writeInt(t.minFilter);
                out.writeInt(t.magFilter);
                out.writeInt(t.wrapS);
                out.writeInt(t.wrapT);
            }
            out.writeBoolean(o.blend);
            out.writeInt(o.srcRGB);
            out.writeInt(o.dstRGB);
            out.writeInt(o.srcA);
            out.writeInt(o.dstA);
            out.writeInt(o.eqRGB);
            out.writeInt(o.eqA);
            out.writeBoolean(o.depthTest);
            out.writeInt(o.depthFunc);
            out.writeBoolean(o.cull);
            out.writeInt(o.cullMode);
            out.writeInt(o.frontFace);
            out.writeBoolean(o.logicOp);
            out.writeInt(o.logicOpMode);
            out.writeBoolean(o.polyFill);
            out.writeFloat(o.polyFactor);
            out.writeFloat(o.polyUnits);
            out.writeInt(o.attribs.length);
            for (Attrib a : o.attribs) {
                out.writeInt(a.index);
                out.writeInt(a.size);
                out.writeInt(a.type);
                out.writeInt(a.stride);
                out.writeInt(a.buffer);
                out.writeBoolean(a.normalized);
                out.writeBoolean(a.integer);
                out.writeLong(a.offset);
            }
            out.writeInt(o.buffers.length);
            for (byte[] b : o.buffers) {
                writeBytes(out, b);
            }
            out.writeInt(o.mode);
            out.writeInt(o.count);
            out.writeInt(o.indexType);
            writeBytes(out, o.indices);
            out.writeInt(o.posAttrib);
            out.writeBoolean(o.local != null);
            if (o.local != null) {
                out.writeInt(o.local.length);
                for (float v : o.local) {
                    out.writeFloat(v);
                }
            }
        }
    }

    private static void writeBytes(DataOutputStream out, byte[] b) throws IOException {
        out.writeInt(b.length);
        out.write(b);
    }

    private static byte[] deflate(byte[] raw) {
        Deflater d = new Deflater(1);
        d.setInput(raw);
        d.finish();
        ByteArrayOutputStream bo = new ByteArrayOutputStream(Math.max(64, raw.length / 4));
        byte[] buf = new byte[1 << 16];
        while (!d.finished()) {
            int n = d.deflate(buf);
            bo.write(buf, 0, n);
        }
        d.end();
        return bo.toByteArray();
    }

    // ---------------------------------------------------------------- reading

    /** Reads only the environment header (fingerprint, sizes). */
    /** The plain frame's last draw or blit lands in an offscreen framebuffer, not in the frame (see GlCapture.refusal). */
    public boolean endsOffscreen() {
        if (frames.isEmpty()) {
            return false;
        }
        List<Op> f = frames.get(0);
        for (int i = f.size() - 1; i >= 0; i--) {
            Op o = f.get(i);
            if (o.type != OP_CLEAR) {
                return o.target != 0;
            }
        }
        return false;
    }

    public static Scene readHeader(Path file) throws IOException {
        try (InputStream is = Files.newInputStream(file); DataInputStream in = new DataInputStream(new BufferedInputStream(is, 4096))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION) {
                return null;
            }
            Scene s = new Scene();
            s.fingerprint = in.readUTF();
            s.glRenderer = in.readUTF();
            s.recordDate = in.readUTF();
            s.screenClass = in.readUTF();
            s.fbW = in.readInt();
            s.fbH = in.readInt();
            s.winW = in.readInt();
            s.winH = in.readInt();
            return s;
        }
    }

    /** Reads the header and everything but texture pixels; returns null when the file is not a valid scene. */
    public static Scene read(Path file) throws IOException {
        try (InputStream is = Files.newInputStream(file)) {
            return read(is);
        }
    }

    public static Scene read(InputStream is) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(is, 1 << 16));
        if (in.readInt() != MAGIC || in.readInt() != VERSION) {
            return null;
        }
        Scene s = new Scene();
        s.fingerprint = in.readUTF();
        s.glRenderer = in.readUTF();
        s.recordDate = in.readUTF();
        s.screenClass = in.readUTF();
        s.fbW = in.readInt();
        s.fbH = in.readInt();
        s.winW = in.readInt();
        s.winH = in.readInt();
        s.guiW = in.readInt();
        s.guiH = in.readInt();
        s.guiScale = in.readDouble();
        s.panoramaSpeed = in.readFloat();
        s.pitch = in.readFloat();
        s.barRows = in.readInt();
        int n = in.readInt();
        for (int i = 0; i < n; i++) {
            Widget w = new Widget();
            w.x = in.readInt();
            w.y = in.readInt();
            w.w = in.readInt();
            w.h = in.readInt();
            w.quit = in.readBoolean();
            w.label = in.readUTF();
            String act = in.readUTF();
            w.action = act.isEmpty() ? null : act;
            w.owner = in.readUTF();
            w.ax = in.readInt();
            w.ay = in.readInt();
            w.bx = in.readInt();
            w.by = in.readInt();
            s.widgets.add(w);
        }
        n = in.readInt();
        for (int i = 0; i < n; i++) {
            Program p = new Program();
            int a = in.readInt();
            p.attribNames = new String[a];
            p.attribLocs = new int[a];
            for (int k = 0; k < a; k++) {
                p.attribNames[k] = in.readUTF();
                p.attribLocs[k] = in.readInt();
            }
            int sh = in.readInt();
            p.shaderTypes = new int[sh];
            p.sources = new String[sh];
            for (int k = 0; k < sh; k++) {
                p.shaderTypes[k] = in.readInt();
                p.sources[k] = new String(readBytes(in), java.nio.charset.StandardCharsets.UTF_8);
            }
            s.programs.add(p);
        }
        n = in.readInt();
        for (int i = 0; i < n; i++) {
            s.frames.add(readOps(in));
        }
        n = in.readInt();
        for (int i = 0; i < n; i++) {
            Splash sp = new Splash();
            sp.kind = in.readInt();
            sp.text = in.readUTF();
            sp.fontWidth = in.readInt();
            sp.ops.addAll(readOps(in));
            s.splashes.add(sp);
        }
        for (int i = 0; i < 16; i++) {
            s.splashBase[i] = in.readFloat();
        }
        s.splashScreenW = in.readInt();
        s.splashColor = in.readInt();
        s.mainColorTex = in.readInt();
        s.mainDepthTex = in.readInt();
        n = in.readInt();
        for (int i = 0; i < n; i++) {
            Fbo f = new Fbo();
            f.w = in.readInt();
            f.h = in.readInt();
            f.color = in.readInt();
            f.depth = in.readInt();
            f.depthRenderbuffer = in.readInt();
            s.fbos.add(f);
        }
        n = in.readInt();
        for (int i = 0; i < n; i++) {
            Texture t = new Texture();
            t.w = in.readInt();
            t.h = in.readInt();
            t.internalFormat = in.readInt();
            t.renderTarget = in.readBoolean();
            int lv = in.readInt();
            t.lw = new int[lv];
            t.lh = new int[lv];
            t.levels = new byte[lv][];
            t.packed = new byte[lv][];
            for (int l = 0; l < lv; l++) {
                t.lw[l] = in.readInt();
                t.lh[l] = in.readInt();
                t.levels[l] = new byte[in.readInt()];
                t.packed[l] = readBytes(in);
            }
            s.textures.add(t);
        }
        if (in.readInt() != MAGIC) {
            return null;
        }
        return s;
    }

    /** Inflates every texture level, in parallel. */
    public void inflateTextures() {
        List<CompletableFuture<Void>> jobs = new ArrayList<>();
        for (Texture t : textures) {
            if (t.packed == null) {
                continue;
            }
            for (int l = 0; l < t.levels.length; l++) {
                final int level = l;
                jobs.add(CompletableFuture.runAsync(() -> {
                    Inflater inf = new Inflater();
                    try {
                        inf.setInput(t.packed[level]);
                        int off = 0;
                        byte[] out = t.levels[level];
                        while (off < out.length && !inf.finished()) {
                            int k = inf.inflate(out, off, out.length - off);
                            if (k == 0 && (inf.needsInput() || inf.needsDictionary())) {
                                break;
                            }
                            off += k;
                        }
                        if (off != out.length) {
                            throw new IllegalStateException("texture data short");
                        }
                    } catch (DataFormatException e) {
                        throw new IllegalStateException(e);
                    } finally {
                        inf.end();
                    }
                }));
            }
        }
        CompletableFuture.allOf(jobs.toArray(CompletableFuture[]::new)).join();
        for (Texture t : textures) {
            t.packed = null;
        }
    }

    private static List<Op> readOps(DataInputStream in) throws IOException {
        int n = in.readInt();
        List<Op> ops = new ArrayList<>(n);
        for (int k = 0; k < n; k++) {
            Op o = new Op();
            o.type = in.readInt();
            o.target = in.readInt();
            for (int i = 0; i < 4; i++) {
                o.viewport[i] = in.readInt();
            }
            o.scissor = in.readBoolean();
            for (int i = 0; i < 4; i++) {
                o.scissorBox[i] = in.readInt();
            }
            for (int i = 0; i < 4; i++) {
                o.colorMask[i] = in.readBoolean();
            }
            o.depthMask = in.readBoolean();
            if (o.type == OP_BLIT) {
                o.blitSource = in.readInt();
                o.blitMask = in.readInt();
                o.blitFilter = in.readInt();
                for (int i = 0; i < 4; i++) {
                    o.blitSrc[i] = in.readInt();
                }
                for (int i = 0; i < 4; i++) {
                    o.blitDst[i] = in.readInt();
                }
                ops.add(o);
                continue;
            }
            if (o.type == OP_CLEAR) {
                o.clearMask = in.readInt();
                for (int i = 0; i < 4; i++) {
                    o.clearColor[i] = in.readFloat();
                }
                o.clearDepth = in.readDouble();
                ops.add(o);
                continue;
            }
            o.program = in.readInt();
            o.tag = in.readInt();
            o.panoPass = in.readInt();
            o.uniforms = new Uniform[in.readInt()];
            for (int i = 0; i < o.uniforms.length; i++) {
                Uniform u = new Uniform();
                u.name = in.readUTF();
                u.type = in.readInt();
                boolean f = in.readBoolean();
                int c = in.readInt();
                if (f) {
                    u.f = new float[c];
                    for (int j = 0; j < c; j++) {
                        u.f[j] = in.readFloat();
                    }
                } else {
                    u.i = new int[c];
                    for (int j = 0; j < c; j++) {
                        u.i[j] = in.readInt();
                    }
                }
                o.uniforms[i] = u;
            }
            o.tex = new Tex[in.readInt()];
            for (int i = 0; i < o.tex.length; i++) {
                Tex t = new Tex();
                t.unit = in.readInt();
                t.texture = in.readInt();
                t.minFilter = in.readInt();
                t.magFilter = in.readInt();
                t.wrapS = in.readInt();
                t.wrapT = in.readInt();
                o.tex[i] = t;
            }
            o.blend = in.readBoolean();
            o.srcRGB = in.readInt();
            o.dstRGB = in.readInt();
            o.srcA = in.readInt();
            o.dstA = in.readInt();
            o.eqRGB = in.readInt();
            o.eqA = in.readInt();
            o.depthTest = in.readBoolean();
            o.depthFunc = in.readInt();
            o.cull = in.readBoolean();
            o.cullMode = in.readInt();
            o.frontFace = in.readInt();
            o.logicOp = in.readBoolean();
            o.logicOpMode = in.readInt();
            o.polyFill = in.readBoolean();
            o.polyFactor = in.readFloat();
            o.polyUnits = in.readFloat();
            o.attribs = new Attrib[in.readInt()];
            for (int i = 0; i < o.attribs.length; i++) {
                Attrib a = new Attrib();
                a.index = in.readInt();
                a.size = in.readInt();
                a.type = in.readInt();
                a.stride = in.readInt();
                a.buffer = in.readInt();
                a.normalized = in.readBoolean();
                a.integer = in.readBoolean();
                a.offset = in.readLong();
                o.attribs[i] = a;
            }
            o.buffers = new byte[in.readInt()][];
            for (int i = 0; i < o.buffers.length; i++) {
                o.buffers[i] = readBytes(in);
            }
            o.mode = in.readInt();
            o.count = in.readInt();
            o.indexType = in.readInt();
            o.indices = readBytes(in);
            o.posAttrib = in.readInt();
            if (in.readBoolean()) {
                o.local = new float[in.readInt()];
                for (int i = 0; i < o.local.length; i++) {
                    o.local[i] = in.readFloat();
                }
            }
            ops.add(o);
        }
        return ops;
    }

    private static byte[] readBytes(DataInputStream in) throws IOException {
        byte[] b = new byte[in.readInt()];
        in.readFully(b);
        return b;
    }

    /**
     * Null when two recorded ops draw the same thing, else a short reason. The panorama's model view matrix and the
     * splash glyph positions are not compared (they move by design and are recomputed at replay).
     */
    public static String differs(Op a, Op b) {
        if (a.type != b.type || a.tag != b.tag || a.panoPass != b.panoPass || a.target != b.target) {
            return "kind";
        }
        if (a.type == OP_BLIT) {
            return a.blitSource == b.blitSource && a.blitMask == b.blitMask && a.blitFilter == b.blitFilter
                    && java.util.Arrays.equals(a.blitSrc, b.blitSrc) && java.util.Arrays.equals(a.blitDst, b.blitDst) ? null : "blit";
        }
        if (!java.util.Arrays.equals(a.viewport, b.viewport) || a.scissor != b.scissor || !java.util.Arrays.equals(a.scissorBox, b.scissorBox)
                || !java.util.Arrays.equals(a.colorMask, b.colorMask) || a.depthMask != b.depthMask) {
            return "state";
        }
        if (a.type == OP_CLEAR) {
            return a.clearMask == b.clearMask && java.util.Arrays.equals(a.clearColor, b.clearColor) && a.clearDepth == b.clearDepth ? null : "clear";
        }
        if (a.program != b.program || a.blend != b.blend || a.srcRGB != b.srcRGB || a.dstRGB != b.dstRGB || a.srcA != b.srcA
                || a.dstA != b.dstA || a.eqRGB != b.eqRGB || a.eqA != b.eqA || a.depthTest != b.depthTest || a.depthFunc != b.depthFunc
                || a.cull != b.cull || a.cullMode != b.cullMode || a.frontFace != b.frontFace || a.logicOp != b.logicOp
                || a.logicOpMode != b.logicOpMode || a.polyFill != b.polyFill || a.polyFactor != b.polyFactor || a.polyUnits != b.polyUnits) {
            return "render state";
        }
        if (a.uniforms.length != b.uniforms.length) {
            return "uniforms";
        }
        for (int i = 0; i < a.uniforms.length; i++) {
            Uniform x = a.uniforms[i], y = b.uniforms[i];
            if (!x.name.equals(y.name) || x.type != y.type) {
                return "uniforms";
            }
            if (a.tag == TAG_PANORAMA && x.name.equals("ModelViewMat")) {
                continue;
            }
            if (!java.util.Arrays.equals(x.f, y.f) || !java.util.Arrays.equals(x.i, y.i)) {
                return "uniform " + x.name;
            }
        }
        if (a.tex.length != b.tex.length) {
            return "textures";
        }
        for (int i = 0; i < a.tex.length; i++) {
            Tex x = a.tex[i], y = b.tex[i];
            if (x.unit != y.unit || x.texture != y.texture || x.minFilter != y.minFilter || x.magFilter != y.magFilter
                    || x.wrapS != y.wrapS || x.wrapT != y.wrapT) {
                return "texture";
            }
        }
        if (a.mode != b.mode || a.count != b.count || a.indexType != b.indexType || !java.util.Arrays.equals(a.indices, b.indices)) {
            return "indices";
        }
        if (a.attribs.length != b.attribs.length || a.buffers.length != b.buffers.length) {
            return "vertex layout";
        }
        for (int i = 0; i < a.attribs.length; i++) {
            Attrib x = a.attribs[i], y = b.attribs[i];
            if (x.index != y.index || x.size != y.size || x.type != y.type || x.stride != y.stride || x.buffer != y.buffer
                    || x.normalized != y.normalized || x.integer != y.integer || x.offset != y.offset) {
                return "vertex layout";
            }
        }
        if (a.tag != TAG_SPLASH) {
            for (int i = 0; i < a.buffers.length; i++) {
                if (!java.util.Arrays.equals(a.buffers[i], b.buffers[i])) {
                    return "vertices";
                }
            }
        }
        return null;
    }

    /** Total bytes of texture pixels (for the log). */
    public long textureBytes() {
        long n = 0;
        for (Texture t : textures) {
            for (byte[] l : t.levels) {
                n += l.length;
            }
        }
        return n;
    }

    public int opCount() {
        int n = 0;
        for (List<Op> f : frames) {
            n += f.size();
        }
        return n;
    }
}
