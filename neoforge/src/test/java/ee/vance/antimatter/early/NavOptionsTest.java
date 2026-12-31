package ee.vance.antimatter.early;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NavOptionsTest {
    /** Every value of an int range survives slider and back, like the game's IntRange (min 0, max 1, +0.5 in between). */
    @Test
    void intRangeRoundTrips() {
        NavOptions.IntSlide rd = new NavOptions.IntSlide("renderDistance", "options.renderDistance", "12", 2, 32, NavOptions.CHUNKS);
        for (int v = 2; v <= 32; v++) {
            assertEquals(Integer.toString(v), rd.fromSlider(rd.toSlider(Integer.toString(v))));
        }
        assertEquals(0.0, rd.toSlider("2"));
        assertEquals(1.0, rd.toSlider("32"));
        assertEquals((12 + 0.5 - 2) / 31.0, rd.toSlider("12"), 1e-9);
    }

    @Test
    void framerateAndEntityDistanceAreMapped() {
        NavOptions.IntSlide fps = (NavOptions.IntSlide) NavOptions.video(4).stream().filter(o -> o.key.equals("maxFps")).findFirst().orElseThrow();
        assertEquals("260", fps.fromSlider(1.0));
        assertEquals("10", fps.fromSlider(0.0));
        assertEquals("120", fps.fromSlider(fps.toSlider("120")));
        NavOptions.IntSlide ed = (NavOptions.IntSlide) NavOptions.video(4).stream().filter(o -> o.key.equals("entityDistanceScaling")).findFirst().orElseThrow();
        assertEquals("1.0", ed.fromSlider(ed.toSlider("1.0")));
        assertEquals("5.0", ed.fromSlider(1.0));
    }

    /** FOV is stored normalised like the game's codec: (fov - 70) / 40. */
    @Test
    void fovIsStoredNormalised() {
        NavOptions.Slide fov = (NavOptions.Slide) NavOptions.fov();
        assertEquals("0.0", fov.fromSlider(fov.toSlider("0.0")));
        assertEquals("1.0", fov.fromSlider(1.0));
        assertEquals("-1.0", fov.fromSlider(0.0));
    }

    @Test
    void setRewritesOnlyItsLine(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("options.txt"), "version:3955\ngraphicsMode:0\nlang:en_us\n");
        NavOptions o = NavOptions.load(dir);
        o.set("graphicsMode", "1");
        o.set("renderDistance", "8");
        assertEquals(List.of("version:3955", "graphicsMode:1", "lang:en_us", "renderDistance:8"), Files.readAllLines(dir.resolve("options.txt")));
        assertEquals("1", o.changes().get("graphicsMode"));
    }

    /** Full screen is done at once: the file says so for the game to read, and nothing is left for the hand-over that would undo a later F11. */
    @Test
    void whatTheWindowIsFollowsTheKey(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path file = dir.resolve("options.txt");
        Files.writeString(file, "version:3955\nfullscreen:true\nlang:en_us\n");
        NavOptions o = NavOptions.load(dir);
        o.set("fullscreen", "false"); // the switch in the early Video Settings
        assertEquals("false", o.changes().get("fullscreen"));
        o.follow("fullscreen", "false", true);
        assertTrue(o.changes().isEmpty());
        o.follow("fullscreen", "true", true); // F11
        assertEquals("true", o.get("fullscreen", "false"));
        assertEquals(List.of("version:3955", "fullscreen:true", "lang:en_us"), Files.readAllLines(file));
        o.follow("fullscreen", "false", false); // the game has read its options: the file is its own now
        assertEquals("false", o.get("fullscreen", "true"));
        assertEquals(List.of("version:3955", "fullscreen:true", "lang:en_us"), Files.readAllLines(file));
        assertTrue(o.changes().isEmpty());
    }

    /** No line for what is the default anyway, and no options.txt where there is none (Default Options). */
    @Test
    void theKeyMakesNoFile(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        NavOptions o = NavOptions.load(dir);
        o.follow("fullscreen", "false", true);
        o.follow("fullscreen", "true", true);
        assertEquals("true", o.get("fullscreen", "false"));
        assertTrue(Files.notExists(dir.resolve("options.txt")));
    }

    /** First launch: the pack's Default Options copy is what shows, and options.txt is left for Default Options to create. */
    @Test
    void firstLaunchNeverCreatesOptions(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path def = dir.resolve("config").resolve("defaultoptions");
        Files.createDirectories(def);
        Files.writeString(def.resolve("options.txt"), "guiScale:3\nresourcePacks:[\"vanilla\",\"file/BigPack\"]\n");
        NavOptions o = NavOptions.load(dir);
        assertEquals("3", o.get("guiScale", "0"));
        o.set("guiScale", "2");
        assertTrue(Files.notExists(dir.resolve("options.txt")));
        assertTrue(Files.notExists(dir.resolve("options.txt.antimatter-tmp")));
        assertEquals("2", o.changes().get("guiScale"));
        assertEquals("2", o.get("guiScale", "0"));
    }

    @Test
    void mixinTargetsAreFound() {
        assertEquals("net/minecraft/client/gui/screens/TitleScreen", MenuMods.target(mixin("net/minecraft/client/gui/screens/TitleScreen", true)));
        assertEquals("net/minecraft/client/gui/screens/LoadingOverlay", MenuMods.target(mixin("net.minecraft.client.gui.screens.LoadingOverlay", false)));
        assertNull(MenuMods.target(mixin("net/minecraft/client/gui/screens/PauseScreen", true)));
    }

    /** A class annotated @Mixin(value = target) or @Mixin(targets = "target"). */
    private static byte[] mixin(String target, boolean asClass) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "x/mixin/TestMixin", null, "java/lang/Object", null);
        var av = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        var arr = av.visitArray(asClass ? "value" : "targets");
        arr.visit(null, asClass ? Type.getObjectType(target) : target);
        arr.visitEnd();
        av.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void knownMenuModIsFoundByItsId() throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(bo)) {
            z.putNextEntry(new java.util.zip.ZipEntry("META-INF/neoforge.mods.toml"));
            z.write("[[mods]]\nmodId=\"fancymenu\"\ndisplayName=\"FancyMenu\"\n".getBytes());
            z.closeEntry();
        }
        String r = MenuMods.scan(bo.toByteArray(), 0);
        assertTrue(r != null && r.startsWith("FancyMenu"), r);
    }
}
