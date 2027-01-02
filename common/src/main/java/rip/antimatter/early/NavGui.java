package rip.antimatter.early;

import java.util.*;
import java.nio.IntBuffer;
import org.lwjgl.BufferUtils;
import static org.lwjgl.opengl.GL11.*;

/** The early and in-game menus share a compatibility-profile renderer. One strip of quads per texture. */
final class NavGui implements Glow.Canvas {
    final VanillaTitle vt;
    final NavFont font;
    /** Antimatter's own menus: in the color the player has chosen, and in the language of the game. */
    final Glow.Canvas light = new Glow.Canvas() {
        @Override public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
            NavGui.this.quad(x0, y0, x1, y1, Tint.light(tl), Tint.light(tr), Tint.light(bl), Tint.light(br));
        }

        @Override public void text(String s, float x, float y, float size, int argb) {
            NavGui.this.text(Say.t(s), x, y, size, Tint.words(argb));
        }

        @Override public int width(String s) { return NavGui.this.width(Say.t(s)); }

        @Override public float pixel() { return NavGui.this.pixel(); }
    };
    private final Map<String, int[]> textures = new HashMap<>();
    private final ArrayDeque<int[]> clips = new ArrayDeque<>();
    private final Blur blur = new Blur();
    private int pixelWidth;
    private boolean theme, drawing, attributes;
    private int texture = -1, height, width, pixels;
    int scale;

    static NavGui create(VanillaTitle t) { return new NavGui(t); }

    private NavGui(VanillaTitle t) {
        vt = t;
        font = NavFont.load(t);
    }

    void begin(int fbo, int fbW, int fbH, int guiScale, boolean video) {
        theme = video;
        pixelWidth = fbW;
        pixels = fbH;
        scale = guiScale;
        width = (fbW + scale - 1) / scale;
        height = (fbH + scale - 1) / scale;
        clips.clear();
        if (vt.live) GameFont.sync();
        else {
            glMatrixMode(GL_PROJECTION);
            glPushMatrix();
            glLoadIdentity();
            glOrtho(0, (double) fbW / scale, (double) fbH / scale, 0, -1, 1);
            glMatrixMode(GL_MODELVIEW);
            glPushMatrix();
            glLoadIdentity();
        }
        resume();
        if (!vt.live) glViewport(0, 0, fbW, fbH);
    }

    private void resume() {
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        attributes = true;
        glDisable(GL_ALPHA_TEST);
        glDisable(GL_DEPTH_TEST);
        glDepthMask(false);
        glDisable(GL_CULL_FACE);
        glDisable(GL_FOG);
        glDisable(GL_LIGHTING);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glShadeModel(GL_SMOOTH);
        clip();
        texture = -1;
    }

    private void pause() {
        flush();
        if (attributes) {
            glPopAttrib();
            attributes = false;
        }
    }

    void end() {
        pause();
        if (vt.live) GameFont.finish();
        else {
            glMatrixMode(GL_PROJECTION);
            glPopMatrix();
            glMatrixMode(GL_MODELVIEW);
            glPopMatrix();
        }
    }

    boolean glowing() { return theme; }
    public float pixel() { return 1f / scale; }
    public int width(String s) { return font.width(s); }

    void flush() {
        if (drawing) {
            glEnd();
            drawing = false;
        }
    }

    private void use(int id) {
        if (drawing && texture == id) return;
        flush();
        if (texture != id) {
            if (id == 0) glDisable(GL_TEXTURE_2D);
            else {
                glEnable(GL_TEXTURE_2D);
                glBindTexture(GL_TEXTURE_2D, id);
            }
            texture = id;
        }
        glBegin(GL_QUADS);
        drawing = true;
    }

    private static void color(int c) {
        glColor4ub((byte) (c >>> 16), (byte) (c >>> 8), (byte) c, (byte) (c >>> 24));
    }

    public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
        use(0);
        color(tl); glVertex2f(x0, y0);
        color(bl); glVertex2f(x0, y1);
        color(br); glVertex2f(x1, y1);
        color(tr); glVertex2f(x1, y0);
    }

    void fill(int x0, int y0, int x1, int y1, int c) { quad(x0, y0, x1, y1, c, c, c, c); }

    int[] texture(String key) {
        if (!textures.containsKey(key)) putTexture(key, vt.image(key));
        return textures.get(key);
    }

    boolean hasTexture(String key) { return textures.containsKey(key); }

    void putTexture(String key, VanillaTitle.Img img) {
        if (img == null) { textures.put(key, null); return; }
        flush();
        int[] old = textures.get(key);
        if (old != null) glDeleteTextures(old[0]);
        int id = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, id);
        texture = -1;
        int filter = key.contains("panorama") ? GL_LINEAR : GL_NEAREST;
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
        IntBuffer buf = BufferUtils.createIntBuffer(img.pixels.length);
        buf.put(img.pixels).flip();
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, img.width, img.height, 0, 32993, 33639, buf);
        textures.put(key, new int[]{id, img.width, img.height});
    }

    void delete() {
        flush();
        blur.delete();
        for (int[] t : textures.values()) if (t != null) glDeleteTextures(t[0]);
        textures.clear();
    }

    void blit(String key, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
        if ("antimatter:white".equals(key)) { quad(x0, y0, x1, y1, argb, argb, argb, argb); return; }
        int[] entry = texture(key);
        if (entry == null) return;
        use(entry[0]);
        color(argb);
        glTexCoord2f(u0, v0); glVertex2f(x0, y0);
        glTexCoord2f(u0, v1); glVertex2f(x0, y1);
        glTexCoord2f(u1, v1); glVertex2f(x1, y1);
        glTexCoord2f(u1, v0); glVertex2f(x1, y0);
    }

    void blitTex(String key, int x, int y, float u, float v, int w, int h, int tw, int th, int argb) {
        if (key.endsWith("list_background.png")) { fill(x, y, x + w, y + h, 0x80000000); return; }
        if (key.endsWith("separator.png")) { fill(x, y, x + w, y + h, 0x99303030); return; }
        blit(key, x, y, x + w, y + h, u / tw, v / th, (u + w) / tw, (v + h) / th, argb);
    }

    void sprite(String name, int x, int y, int w, int h) { sprite(name, x, y, w, h, -1); }

    void sprite(String name, int x, int y, int w, int h, int argb) {
        boolean hot = name.endsWith("_highlighted");
        if (name.startsWith("widget/text_field") || name.startsWith("widget/checkbox")) {
            fill(x, y, x + w, y + h, hot ? -1 : 0xffa0a0a0);
            fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xff000000);
            if (name.contains("selected")) centered("x", x + w / 2, y + (h - 8) / 2, -1);
        } else if (name.startsWith("widget/scroller")) {
            fill(x, y, x + w, y + h, name.endsWith("background") ? 0xff000000 : 0xff808080);
        } else if (name.startsWith("widget/")) {
            int v = name.endsWith("disabled") || name.endsWith("slider") ? 46 : hot ? 86 : 66;
            int side = Math.min(10, w / 2);
            String k = "textures/gui/widgets.png";
            blit(k, x, y, x + side, y + h, 0, v / 256f, side / 256f, (v + 20) / 256f, argb);
            if (w > 2 * side) blit(k, x + side, y, x + w - side, y + h, side / 256f, v / 256f, (200 - side) / 256f, (v + 20) / 256f, argb);
            blit(k, x + w - side, y, x + w, y + h, (200 - side) / 256f, v / 256f, 200 / 256f, (v + 20) / 256f, argb);
        } else if (name.contains("join")) {
            blitTex("textures/gui/server_selection.png", x, y, 0, hot ? 32 : 0, w, h, 256, 256, argb);
        } else if (name.contains("ping")) {
            blitTex("textures/gui/icons.png", x, y, 0, 176, w, h, 256, 256, argb);
        }
    }

    public void text(String s, float x, float y, float size, int c) {
        if (s.isEmpty() || c >>> 24 < 5) return;
        if (vt.live) {
            pause();
            glPushAttrib(GL_SCISSOR_BIT);
            try {
                clip();
                GameFont.draw(s, x, y, size, c);
            } finally {
                glPopAttrib();
                resume();
            }
        } else {
            for (int i = 0; i < s.length(); i++) {
                int ch = s.charAt(i);
                if (ch > 255) ch = '?';
                if (ch != 32) {
                    float u = (ch & 15) / 16f, v = (ch >>> 4) / 16f;
                    blit("textures/font/ascii.png", x, y, x + size * 8, y + size * 8, u, v, u + .0625f, v + .0625f, c);
                }
                x += size * font.widths[ch];
            }
        }
    }

    float text(String s, float x, float y, int argb, boolean shadow) {
        if (argb >>> 24 == 0) argb |= 0xff000000;
        if (shadow) text(s, x + 1, y + 1, 1, (argb & 0xff000000) | (argb & 0xfcfcfc) >> 2);
        text(s, x, y, 1, argb);
        return x + width(s);
    }

    // Draw directly in early GUI coordinates, before the game has a font renderer.
    void splash(String words, int width) {
        if (words.isEmpty() || vt.live) return;
        int[] page = texture("textures/font/ascii.png");
        if (page == null) return;
        long ms = org.lwjgl.Sys.getTime() * 1000L / org.lwjgl.Sys.getTimerResolution();
        float pulse = 1.8f - .1f * Math.abs((float) Math.sin(ms % 1000L * .0062831853));
        int span = font.width(words);
        float size = pulse * 100 / (span + 32);
        float c = .9396926f * size, s = -.34202015f * size;
        use(page[0]);
        for (int shade = 1; shade >= 0; shade--) {
            color(shade == 1 ? 0xff3f3f00 : 0xffffff00);
            int x = -span / 2 + shade, y = -8 + shade;
            for (int i = 0; i < words.length(); i++) {
                int ch = words.charAt(i);
                if (ch != 32) {
                    float u = (ch & 15) / 16f, v = (ch >>> 4) / 16f;
                    float a = width / 2 + 90 + c * x - s * y, b = 70 + s * x + c * y;
                    glTexCoord2f(u, v); glVertex2f(a, b);
                    glTexCoord2f(u, v + .0625f); glVertex2f(a - 8*s, b + 8*c);
                    glTexCoord2f(u + .0625f, v + .0625f); glVertex2f(a + 8*(c-s), b + 8*(s+c));
                    glTexCoord2f(u + .0625f, v); glVertex2f(a + 8*c, b + 8*s);
                }
                x += font.widths[ch];
            }
        }
    }

    void centered(String s, int cx, int y, int argb) {
        text(s, cx - font.width(s) / 2, y, argb, true);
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

    void scissor(int x0, int y0, int x1, int y1) {
        scissorPixels(x0 * scale, y0 * scale, x1 * scale, y1 * scale);
    }

    void scissorPixels(int x0, int y0, int x1, int y1) {
        flush();
        int[] previous = clips.peek();
        if (previous != null) {
            x0 = Math.max(x0, previous[0]); y0 = Math.max(y0, previous[1]);
            x1 = Math.min(x1, previous[2]); y1 = Math.min(y1, previous[3]);
        }
        clips.push(new int[]{x0, y0, x1, y1});
        clip();
    }

    void noScissor() {
        flush();
        if (!clips.isEmpty()) clips.pop();
        clip();
    }

    private void clip() {
        int[] area = clips.peek();
        if (area == null) glDisable(GL_SCISSOR_TEST);
        else {
            glEnable(GL_SCISSOR_TEST);
            glScissor(area[0], pixels - area[3], Math.max(0, area[2] - area[0]),
                    Math.max(0, area[3] - area[1]));
        }
    }

    /** The cubemap uses a private matrix pair, restored before the game draws a letter. */
    void panorama(float yaw) {
        flush();
        glMatrixMode(GL_PROJECTION);
        glPushMatrix();
        glLoadIdentity();
        double side = Math.tan(Math.toRadians(60)) * .9375 * width / Math.max(width, height);
        double up = side * height / Math.max(1, width);
        glFrustum(-side, side, -up, up, 1, 8);
        glMatrixMode(GL_MODELVIEW);
        glPushMatrix();
        glLoadIdentity();
        glRotatef(20f + 25f * (float) Math.sin(yaw / 40f), 1, 0, 0);
        glRotatef(yaw, 0, 1, 0);
        for (int i = 0; i < 6; i++) {
            int[] entry = texture("textures/gui/title/background/panorama_" + i + ".png");
            if (entry == null) continue;
            glPushMatrix();
            if (i < 4) glRotatef(-90 * i, 0, 1, 0);
            else glRotatef(i == 4 ? 90 : -90, 1, 0, 0);
            use(entry[0]);
            color(-1);
            glTexCoord2f(0, 0); glVertex3f(-2, 2, -2);
            glTexCoord2f(0, 1); glVertex3f(-2, -2, -2);
            glTexCoord2f(1, 1); glVertex3f(2, -2, -2);
            glTexCoord2f(1, 0); glVertex3f(2, 2, -2);
            flush();
            glPopMatrix();
        }
        glPopMatrix();
        glMatrixMode(GL_PROJECTION);
        glPopMatrix();
        glMatrixMode(GL_MODELVIEW);
    }

    void blur(int amount, boolean paused) {
        flush();
        blur.draw(pixelWidth, pixels, amount, paused);
        texture = -1;
    }

    void background(float yaw, int radius) {
        if (theme) {
            boolean world = vt.live && GameFont.inWorld();
            if (!world) panorama(-yaw);
            blur(radius * scale, world && GameFont.paused());
            if (!world) fill(0, 0, width, height, 0x98000000);
            return;
        }
        blitTex("textures/gui/options_background.png", 0, 0, 0, 0, width, height, 32, 32, 0xff404040);
    }
}
