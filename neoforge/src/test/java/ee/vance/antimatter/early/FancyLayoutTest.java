package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** FancyMenu layout reading and the layout math, against numbers measured on the BigPack pack's real title. */
class FancyLayoutTest {
    private static final String LAYOUT = """
            type = fancymenu_layout

            layout-meta {
              identifier = title_screen
              render_custom_elements_behind_vanilla = true
              is_enabled = true
              [loading_requirement_container_meta:abc] = [groups:][instances:]
            }

            customization {
              action = setscale
              scale = 2.0
            }

            customization {
              action = autoscale
              basewidth = 1920
              baseheight = 1009
            }

            element {
              button_element_executable_block_identifier = B1
              [executable_action_instance:A1][action_type:join_last_world] =\s
              [executable_block:B1][type:generic] = [executables:A1;]
              label = Quick-join
              element_type = custom_button
              instance_identifier = quick
              anchor_point = mid-centered
              x = 0
              y = 36
              width = 106
              height = 24
            }

            vanilla_button {
              element_type = vanilla_button
              instance_identifier = 376388
              anchor_point = vanilla
              is_hidden = true
            }
            """;

    @Test
    void parsesBlocksAndMeta() {
        FancyLayout l = FancyLayout.parse(Path.of("t.txt"), LAYOUT);
        assertNotNull(l);
        assertEquals("fancymenu_layout", l.type);
        assertEquals("title_screen", l.identifier());
        assertTrue(l.enabled());
        assertEquals(2, l.all("customization").size());
        FancyLayout.Block e = l.all("element").get(0);
        assertEquals("Quick-join", e.get("label"));
        assertEquals(106, e.i("width", 0));
        assertEquals("[executables:A1;]", e.get("[executable_block:B1][type:generic]"));
        assertNull(FancyLayout.parse(Path.of("x"), "no layout here"));
    }

    @Test
    void scaleAndGuiSizeAsMeasuredOnBigPack() {
        FancyLayout l = FancyLayout.parse(Path.of("t.txt"), LAYOUT);
        double s = FancyTitle.layoutScale(List.of(l), 2, 1280, 720);
        assertEquals(4.0 / 3.0, s, 1e-12);
        // The real title was 961 x 541 at 1280 x 720 (FancyMenu adds one even when the division is exact).
        assertEquals(961, FancyTitle.layoutGuiSize(List.of(l), 1280, s));
        assertEquals(541, FancyTitle.layoutGuiSize(List.of(l), 720, s));
        assertEquals(640, FancyTitle.guiSize(1280, 2.0));
        // A fixed scale alone (Infinity): the window's own rule, 640 x 360 at scale 2.
        FancyLayout fixed = FancyLayout.parse(Path.of("f.txt"), "type = fancymenu_layout\ncustomization {\n  action = setscale\n  scale = 2.0\n}\n");
        assertEquals(640, FancyTitle.layoutGuiSize(List.of(fixed), 1280, 2.0));
        assertEquals(360, FancyTitle.layoutGuiSize(List.of(fixed), 720, 2.0));
    }

    @Test
    void anchors() {
        assertArrayEquals(new int[]{480, 270}, FancyTitle.anchorPoint("mid-centered", 961, 541));
        assertArrayEquals(new int[]{0, 541}, FancyTitle.anchorPoint("bottom-left", 961, 541));
        assertArrayEquals(new int[]{961, 0}, FancyTitle.anchorPoint("top-right", 961, 541));
        assertArrayEquals(new int[]{0, 0}, FancyTitle.anchorPoint("top-left", 961, 541));
    }

    @Test
    void actions() {
        FancyLayout l = FancyLayout.parse(Path.of("t.txt"), LAYOUT);
        assertEquals("join_last_world", FancyTitle.actionOf(l.all("element").get(0)));
        assertEquals("singleplayer", FancyTitle.mapAction("opengui", "select_world_screen"));
        assertEquals("options", FancyTitle.mapAction("opengui", "net.minecraft.client.gui.screens.options.OptionsScreen"));
        assertEquals("open:net.hicham.screenshotgallery.gui.GalleryScreen",
                FancyTitle.mapAction("opengui", "net.hicham.screenshotgallery.gui.GalleryScreen"));
        assertEquals("link:https://example.com", FancyTitle.mapAction("openlink", "https://example.com"));
    }

    @Test
    void colours() {
        assertEquals(0xFFFFC800, FancyTitle.color("#FFC800FF", 0));
        assertEquals(0xFF160415, FancyTitle.color("#160415", 0));
        assertEquals(0x80FFFFFF, FancyTitle.color("#FFFFFF80", 0));
        assertEquals(7, FancyTitle.color("nope", 7));
    }

    @Test
    void keyHeldRequirementHidesAtRest() {
        FancyLayout l = FancyLayout.parse(Path.of("t.txt"), """
                type = fancymenu_layout
                vanilla_button {
                  element_loading_requirement_container_identifier = C
                  [loading_requirement_container_meta:C] = [groups:][instances:R1;R2;]
                  [loading_requirement:is_key_pressed][requirement_mode:if][req_id:R1] = 267
                  [loading_requirement:fancymenu_visibility_requirement_is_any_button_hovered][requirement_mode:if][req_id:R2] =
                  instance_identifier = forge_titlescreen_mods_button
                }
                """);
        assertTrue(FancyTitle.hiddenAtRest(l.all("vanilla_button").get(0)));
    }

    @Test
    void apngFramesComposeAndTime() {
        // 2 x 2 red first frame (100 ms), then a 1 x 1 blue frame at (1, 1) blended over it (200 ms).
        byte[] png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAYAAABytg0kAAAACGFjVEwAAAACAAAAAPONk3AAAAAaZmNUTAAAAAAAAAACAAAAAgAAAAAAAAAAAAEACgAA6FTcAAAAABFJREFUeJxj+M/A8B+EGWAMAEfKB/lnWW63AAAAGmZjVEwAAAABAAAAAQAAAAEAAAABAAAAAQABAAUAAK2pSU0AAAARZmRBVAAAAAJ4nGNgYPj/HwADAgH/9Xul1wAAAABJRU5ErkJggg==");
        Apng.Anim a = Apng.decode(png);
        assertNotNull(a);
        assertEquals(2, a.frames().size());
        assertArrayEquals(new int[]{100, 200}, a.delayMs());
        byte[] f1 = a.frames().get(1);
        assertEquals((byte) 255, f1[0]); // (0, 0) still red
        assertEquals((byte) 255, f1[(1 * 2 + 1) * 4 + 2]); // (1, 1) blue
        assertEquals(1, Apng.decode(png, 1).frames().size());
        assertNull(Apng.decode(new byte[]{1, 2, 3}));
    }

    @Test
    void requirements() {
        assertTrue(FancyLayout.emptyRequirement("[groups:][instances:]"));
        assertFalse(FancyLayout.emptyRequirement("[groups:][instances:a;b;]"));
    }

    @Test
    void checkPassesOnNoiseAndFailsOnAMissingBlock() {
        int w = 64, h = 64;
        ByteBuffer a = ByteBuffer.allocate(w * h * 4), b = ByteBuffer.allocate(w * h * 4);
        for (int i = 0; i < w * h * 4; i++) {
            a.put(i, (byte) 100);
            b.put(i, (byte) (100 + (i % 7))); // small differences everywhere: same screen
        }
        assertTrue(CustomMenus.compare(a, b, w, h, 0).pass());
        for (int y = 10; y < 40; y++) {
            for (int x = 10; x < 40; x++) {
                b.put((y * w + x) * 4, (byte) 250); // a 30 x 30 element missing
            }
        }
        CustomMenus.Check c = CustomMenus.compare(a, b, w, h, 0);
        assertFalse(c.pass());
        assertEquals(900, c.differing());
    }
}
