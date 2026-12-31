package ee.vance.antimatter.boot;

import com.mojang.blaze3d.platform.Window;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.Instant;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

import static org.lwjgl.opengl.GL32C.GL_DRAW_FRAMEBUFFER_BINDING;
import static org.lwjgl.opengl.GL32C.glGetInteger;

/**
 * Game side of {@code boot.instantFancy}'s faithfulness check: once per launch, when the real title screen of a pack
 * with FancyMenu has been open long enough to settle, its frame is compared with the early FancyMenu render
 * ({@link Instant#fancyCheck}). The per-pack verdict decides whether later launches show the early render.
 */
public final class FancyCheck {
    /** FancyMenu delays some elements on first open (1.6 s on the large test modpack); compare after they are in. */
    private static final long SETTLE_NANOS = 3_000_000_000L;
    private static Screen screen;
    private static long opened;
    private static boolean done;
    private static String result = "";

    private FancyCheck() {
    }

    /** After the real screen drew (inside the frame, before it is shown). */
    public static void afterScreen(Screen s, GuiGraphics g, int mouseX, int mouseY, float yaw, long millis) {
        if (done) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (!(s instanceof TitleScreen) || mc.getOverlay() != null) {
                screen = null;
                return;
            }
            if (!Feature.BOOT_INSTANT_FANCY.on() || !Instant.fancyCheckWanted()) {
                if (!Instant.showing()) {
                    done = true;
                    Instant.dropFancy();
                }
                return;
            }
            if (s != screen) {
                screen = s;
                opened = System.nanoTime();
                return;
            }
            if (System.nanoTime() - opened < SETTLE_NANOS) {
                return;
            }
            g.flush();
            Window w = mc.getWindow();
            if (live != null) {
                // This frame was recorded (beforeScreen): learn from it, compare on the next one.
                skinsLearned = true;
                learnFromLive(g);
                return;
            }
            if (!skinsLearned && !Instant.fancyPlayerElements().isEmpty()) {
                return; // the next frame is recorded first
            }
            String r = Instant.fancyCheck(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), w.getWidth(), w.getHeight(), w.getScreenWidth(),
                    w.getScreenHeight(), mouseX, mouseY, yaw, millis);
            if (r != null) {
                done = true;
                result = r;
                Log.info("FancyMenu early title check: " + r);
                Instant.dropFancy();
            }
        } catch (Throwable t) {
            done = true;
            Guard.fail(Feature.BOOT_INSTANT_FANCY, t);
        }
    }

    public static String result() {
        return result;
    }

    private static boolean skinsLearned;
    private static ee.vance.antimatter.early.GlCapture live;
    private static java.util.List<ee.vance.antimatter.early.Scene.Op> liveOps;

    /**
     * The title has a FancyMenu player model and its skin is to be learned: this frame of the real title is recorded as
     * it is drawn (nothing extra is drawn; an offscreen pass would differ: FancyMenu also draws into the game's main
     * target, and the live frame's lights are not the pass's).
     */
    public static void beforeScreen(Screen s) {
        if (done || skinsLearned || live != null || !(s instanceof TitleScreen) || s != screen || opened == 0
                || System.nanoTime() - opened < SETTLE_NANOS) {
            return;
        }
        try {
            if (!Feature.BOOT_INSTANT_FANCY.on() || !Instant.fancyCheckWanted() || Instant.fancyPlayerElements().isEmpty()) {
                return;
            }
            live = Instant.startCapture(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING));
            liveOps = new java.util.ArrayList<>();
            InstantHome.capture = live;
            live.begin(liveOps);
        } catch (Throwable t) {
            live = null;
            InstantHome.capture = null;
            Guard.fail(Feature.BOOT_INSTANT_FANCY, t);
        }
    }

    /** End of the recorded frame: the player model draws give the skin, arm model and lights the real element used. */
    private static void learnFromLive(GuiGraphics g) {
        ee.vance.antimatter.early.GlCapture cap = live;
        live = null;
        try {
            g.flush();
        } finally {
            cap.end();
            InstantHome.capture = null;
        }
        cap.finishTextures();
        java.util.List<String> ids = Instant.fancyPlayerElements();
        int n = 0;
        for (ee.vance.antimatter.early.Scene.Op o : liveOps) {
            Skin sk = skinOf(cap.scene, o);
            if (sk != null && n < ids.size()) {
                Instant.learnPlayerSkin(ids.get(n++), sk.rgba, sk.slim, sk.light0, sk.light1);
            }
        }
        liveOps = null;
        if (n == 0) {
            Log.info("FancyMenu early title: no player model draw found in the title frame to learn its skin from");
        }
    }

    private record Skin(byte[] rgba, boolean slim, float[] light0, float[] light1) {
    }

    /** A recorded draw of a whole player model (288 vertices with normals, 64 x 64 texture on unit 0): its skin. */
    private static Skin skinOf(ee.vance.antimatter.early.Scene s, ee.vance.antimatter.early.Scene.Op o) {
        if (o.type != ee.vance.antimatter.early.Scene.OP_DRAW || o.count != 432) {
            return null;
        }
        ee.vance.antimatter.early.Scene.Program p = s.programs.get(o.program);
        int uvLoc = -1, posLoc = -1;
        boolean normal = false;
        for (int i = 0; i < p.attribNames.length; i++) {
            normal |= p.attribNames[i].equals("Normal");
            if (p.attribNames[i].equals("UV0")) {
                uvLoc = p.attribLocs[i];
            }
            if (p.attribNames[i].equals("Position")) {
                posLoc = p.attribLocs[i];
            }
        }
        if (!normal || uvLoc < 0) {
            return null;
        }
        ee.vance.antimatter.early.Scene.Attrib uv = null, pos = null;
        for (ee.vance.antimatter.early.Scene.Attrib a : o.attribs) {
            if (a.index == uvLoc) {
                uv = a;
            }
            if (a.index == posLoc) {
                pos = a;
            }
        }
        if (uv == null || pos == null) {
            return null;
        }
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(o.buffers[uv.buffer]).order(java.nio.ByteOrder.nativeOrder());
        int count = (b.capacity() - (int) uv.offset) / uv.stride + 1;
        count = Math.min(count, 288);
        float[] uvs = new float[count * 2];
        float extent = 0;
        for (int i = 0; i < count; i++) {
            int at = i * uv.stride + (int) uv.offset;
            if (at + 8 > b.capacity()) {
                break;
            }
            uvs[i * 2] = b.getFloat(at);
            uvs[i * 2 + 1] = b.getFloat(at + 4);
            int pa = i * pos.stride + (int) pos.offset;
            if (pa + 12 <= b.capacity()) {
                extent = Math.max(extent, Math.abs(b.getFloat(pa)) + Math.abs(b.getFloat(pa + 4)));
            }
        }
        if (extent < 1f) {
            return null; // a model at scale 0.0001 (the large test modpack's second one): not visible, its skin says nothing
        }
        Boolean slim = ee.vance.antimatter.early.Instant.slimFromUv(uvs);
        if (slim == null) {
            return null;
        }
        for (ee.vance.antimatter.early.Scene.Tex t : o.tex) {
            if (t.unit == 0 && t.texture >= 0) {
                ee.vance.antimatter.early.Scene.Texture tex = s.textures.get(t.texture);
                if (tex.w == 64 && tex.h == 64 && tex.levels.length > 0 && tex.levels[0].length == 64 * 64 * 4) {
                    float[] l0 = null, l1 = null;
                    for (ee.vance.antimatter.early.Scene.Uniform u : o.uniforms) {
                        if (u.name.equals("Light0_Direction")) {
                            l0 = u.f;
                        } else if (u.name.equals("Light1_Direction")) {
                            l1 = u.f;
                        }
                    }
                    return l0 == null || l1 == null ? null : new Skin(tex.levels[0], slim, l0, l1);
                }
            }
        }
        return null;
    }

    private static boolean loadingDone;
    private static String loadingResult = "";

    /** After the real loading overlay drew (Drippy's layout), before the early render is drawn over it. */
    public static void afterOverlay(GuiGraphics g) {
        if (loadingDone) {
            return;
        }
        try {
            if (!Feature.BOOT_INSTANT_FANCY.on()) {
                loadingDone = true;
                return;
            }
            g.flush();
            Window w = Minecraft.getInstance().getWindow();
            String r = Instant.loadingCheck(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), w.getWidth(), w.getHeight(), w.getScreenWidth(), w.getScreenHeight());
            if (r != null) {
                loadingDone = true;
                loadingResult = r;
                Log.info("Drippy early loading screen check: " + r);
            }
        } catch (Throwable t) {
            loadingDone = true;
            Guard.fail(Feature.BOOT_INSTANT_FANCY, t);
        }
    }

    public static String loadingResult() {
        return loadingResult;
    }
}
