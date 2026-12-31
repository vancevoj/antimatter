package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/**
 * Title extras on a vanilla-style title: programs and textures appended with their indices moved, the extras' plain
 * draws on top of every frame, one hovered frame per extra button, the base scene's own ops untouched, the same extras
 * mergeable again (a relayout), and the blinking update mark's two looks picked by the wall clock.
 */
class TitleExtrasSceneTest {
    private static Scene.Op draw(int program, int texture, int tag, int look) {
        Scene.Op o = new Scene.Op();
        o.type = Scene.OP_DRAW;
        o.program = program;
        o.tag = tag;
        o.panoPass = look;
        Scene.Tex t = new Scene.Tex();
        t.texture = texture;
        o.tex = new Scene.Tex[]{t};
        return o;
    }

    private static Scene base() {
        Scene s = new Scene();
        s.synthetic = true;
        s.programs.add(new Scene.Program());
        s.textures.add(new Scene.Texture());
        s.textures.add(new Scene.Texture());
        for (int i = 0; i < 3; i++) {
            Scene.Widget w = new Scene.Widget();
            w.x = i * 30;
            s.widgets.add(w);
        }
        for (int f = 0; f < 4; f++) {
            List<Scene.Op> ops = new ArrayList<>();
            ops.add(draw(0, 0, Scene.TAG_NONE, 0));
            ops.add(draw(0, 1, Scene.TAG_NONE, 0));
            s.frames.add(ops);
        }
        return s;
    }

    private static Scene extras() {
        Scene e = new Scene();
        e.programs.add(new Scene.Program());
        e.programs.add(new Scene.Program());
        e.textures.add(new Scene.Texture());
        Scene.Widget w = new Scene.Widget();
        w.x = 200;
        w.owner = "create-1.21.1-6.0.10.jar";
        e.widgets.add(w);
        List<Scene.Op> plain = new ArrayList<>();
        plain.add(draw(1, 0, Scene.TAG_NONE, 0));
        plain.add(draw(0, -1, Scene.TAG_BLINK, 0));
        plain.add(draw(0, -1, Scene.TAG_BLINK, 1));
        e.frames.add(plain);
        List<Scene.Op> hovered = new ArrayList<>();
        hovered.add(draw(1, 0, Scene.TAG_NONE, 1));
        hovered.add(draw(0, -1, Scene.TAG_BLINK, 0));
        hovered.add(draw(0, -1, Scene.TAG_BLINK, 1));
        e.frames.add(hovered);
        return e;
    }

    @Test
    void mergesWithMovedIndices() {
        Scene s = base();
        Scene e = extras();
        Scene.addExtras(s, e);
        assertEquals(3, s.programs.size());
        assertEquals(3, s.textures.size());
        assertEquals(4, s.widgets.size());
        assertEquals(1, s.extras);
        assertEquals(5, s.frames.size(), "plain, three base hovers, one extra hovered");
        for (int f = 0; f < 4; f++) {
            List<Scene.Op> ops = s.frames.get(f);
            assertEquals(5, ops.size());
            assertEquals(0, ops.get(0).program, "base ops untouched");
            assertEquals(1, ops.get(1).tex[0].texture);
            assertEquals(2, ops.get(2).program, "extras program 1 moved past the base's one program");
            assertEquals(2, ops.get(2).tex[0].texture, "extras texture 0 moved past the base's two textures");
            assertEquals(1, ops.get(3).program);
            assertEquals(-1, ops.get(3).tex[0].texture, "no texture stays no texture");
        }
        List<Scene.Op> hov = s.frames.get(4);
        assertEquals(5, hov.size(), "base plain frame plus the hovered extras");
        assertEquals(1, hov.get(2).panoPass, "the hovered look of the extra button");
        assertEquals(e.widgets.get(0).x, s.widgets.get(3).x, "same layout: the widget where it was recorded");
        assertNotSame(e.frames.get(0).get(0), s.frames.get(0).get(2), "copies, the extras stay as recorded");
        assertEquals(1, e.frames.get(0).get(0).program);

        Scene again = base();
        Scene.addExtras(again, e);
        assertEquals(2, again.frames.get(0).get(2).program, "a relayout moves the indices from the recorded ones again");
    }

    @Test
    void cropsBigTextureToTheSampledTexels() {
        Scene s = new Scene();
        Scene.Program p = new Scene.Program();
        p.attribNames = new String[]{"Position", "UV0"};
        p.attribLocs = new int[]{0, 1};
        s.programs.add(p);
        Scene.Texture t = new Scene.Texture();
        t.w = 1024;
        t.h = 1024;
        t.internalFormat = 0x8058;
        t.lw = new int[]{1024};
        t.lh = new int[]{1024};
        t.levels = new byte[][]{new byte[1024 * 1024 * 4]};
        t.levels[0][(100 * 1024 + 200) * 4] = 7; // texel (200, 100)
        s.textures.add(t);
        Scene.Op o = draw(0, 0, Scene.TAG_NONE, 0);
        Scene.Uniform u = new Scene.Uniform();
        u.name = "Sampler0";
        u.i = new int[]{0};
        o.uniforms = new Scene.Uniform[]{u};
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(2 * 20).order(java.nio.ByteOrder.nativeOrder());
        b.putFloat(0).putFloat(0).putFloat(0).putFloat(200f / 1024).putFloat(100f / 1024);
        b.putFloat(16).putFloat(16).putFloat(0).putFloat(216f / 1024).putFloat(116f / 1024);
        o.buffers = new byte[][]{b.array()};
        Scene.Attrib pos = new Scene.Attrib();
        pos.index = 0;
        pos.size = 3;
        pos.type = 0x1406;
        pos.stride = 20;
        Scene.Attrib uv = new Scene.Attrib();
        uv.index = 1;
        uv.size = 2;
        uv.type = 0x1406;
        uv.stride = 20;
        uv.offset = 12;
        o.attribs = new Scene.Attrib[]{pos, uv};
        s.frames.add(new ArrayList<>(List.of(o)));
        assertEquals(1, Scene.cropTextures(s));
        assertEquals(18, t.w, "16 texels used plus one all round");
        assertEquals(18, t.h);
        assertEquals(7, t.levels[0][(1 * 18 + 1) * 4], "texel (200, 100) is now (1, 1)");
        java.nio.ByteBuffer c = java.nio.ByteBuffer.wrap(o.buffers[0]).order(java.nio.ByteOrder.nativeOrder());
        assertEquals(1f / 18, c.getFloat(12), 1e-6);
        assertEquals(17f / 18, c.getFloat(32), 1e-6);
    }

    @Test
    void placesAnchoredWidgetsForAnotherLayoutAndDropsUnanchoredOnes() {
        Scene base = base();
        base.fbW = 1920;
        base.fbH = 1080;
        base.guiScale = 3;
        base.guiW = 640;
        base.guiH = 360;
        Scene e = new Scene();
        e.fbW = 854;
        e.fbH = 480;
        e.guiScale = 2;
        e.guiW = 427;
        e.guiH = 240;
        e.programs.add(new Scene.Program());
        Scene.Widget anchored = new Scene.Widget();
        anchored.x = 427 / 2 - 124; // like Create's: left of the button column
        anchored.y = 240 / 4 + 56;
        anchored.w = 20;
        anchored.h = 20;
        anchored.ax = 2;
        anchored.bx = -124;
        anchored.ay = 1;
        anchored.by = 56;
        Scene.Widget loose = new Scene.Widget();
        loose.x = 5;
        loose.y = 5;
        e.widgets.add(anchored);
        e.widgets.add(loose);
        List<Scene.Op> plain = new ArrayList<>();
        Scene.Op a = draw(0, -1, Scene.TAG_WIDGET, 0);
        Scene.Uniform mv = new Scene.Uniform();
        mv.name = "ModelViewMat";
        mv.f = new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, -11000, 1};
        Scene.Uniform pm = new Scene.Uniform();
        pm.name = "ProjMat";
        pm.f = new float[16];
        a.uniforms = new Scene.Uniform[]{mv, pm};
        plain.add(a);
        plain.add(draw(0, -1, Scene.TAG_WIDGET, 1));
        e.frames.add(plain);
        e.frames.add(new ArrayList<>(plain));
        e.frames.add(new ArrayList<>(plain));
        Scene.addExtras(base, e);
        assertEquals(1, base.extras, "the unanchored widget cannot be placed at another size");
        Scene.Widget w = base.widgets.get(3);
        assertEquals(640 / 2 - 124, w.x);
        assertEquals(360 / 4 + 56, w.y);
        Scene.Op placed = base.frames.get(0).get(2);
        assertEquals(3, base.frames.get(0).size(), "base ops plus the anchored widget's op only");
        float[] m = placed.uniforms[0].f;
        assertEquals((640 / 2 - 124) - (427 / 2 - 124), m[12], 1e-6);
        assertEquals((360 / 4 + 56) - (240 / 4 + 56), m[13], 1e-6);
        assertEquals(-11000f, m[14], 1e-6);
        assertEquals(2f / 640f, placed.uniforms[1].f[0], 1e-6, "this layout's GUI projection");
        assertEquals(0f, mv.f[12], "the recorded extras stay as they were");
    }

    @Test
    void blinkLookFollowsWallClock() {
        assertEquals(0, Scene.blinkPhase(0));
        assertEquals(0, Scene.blinkPhase(799));
        assertEquals(1, Scene.blinkPhase(800));
        assertEquals(1, Scene.blinkPhase(1599));
        assertEquals(0, Scene.blinkPhase(1600));
    }

    @Test
    void ownerSurvivesWriteAndRead(@TempDir Path dir) throws Exception {
        Scene e = extras();
        e.fingerprint = "k";
        Path f = dir.resolve("extras.bin");
        e.write(f);
        Scene back = Scene.read(f);
        assertEquals("create-1.21.1-6.0.10.jar", back.widgets.get(0).owner);
        assertEquals(Scene.TAG_BLINK, back.frames.get(0).get(2).tag);
        assertEquals(1, back.frames.get(0).get(2).panoPass);
    }
}
