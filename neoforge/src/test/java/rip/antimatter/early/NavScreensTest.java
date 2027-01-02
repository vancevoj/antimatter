package rip.antimatter.early;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class NavScreensTest {
    @Test void capeButtonSpansOneRowAndQueuesTheRealMenu(@TempDir Path dir) throws Exception {
        var ctor = VanillaTitle.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        Nav nav = new Nav(ctor.newInstance(), dir);
        nav.openFromTitle("options");
        var skin = Nav.sub(nav, "skin");
        nav.push(skin);
        skin.layout(320, 240);
        var rows = (NavUi.ListW<?>) skin.widgets.getFirst();
        assertEquals(5, rows.entries.size());
        var row = (NavUi.OptionRow) rows.entries.getLast();
        assertEquals(1, row.children.size());
        var button = (NavUi.Button) row.children.getFirst();
        assertEquals(310, button.w);
        assertEquals("Antimatter Capes...", button.label.get());
        button.press.accept(button);
        assertEquals("options/skin", nav.queuedPath);
        assertEquals("click", nav.queuedAction);
        assertEquals(button.label.get(), nav.queuedClick);
    }

    private static final String MODS = "mods\tantimatter-shaders";

    @Test
    void coreAloneSkipsAllThreeAddonHooks() {
        var plugin = new rip.antimatter.mixin.AntimatterMixinPlugin();
        for (String hook : List.of("OptionsScreenMixin", "TelemetryConsentMixin", "TelemetrySenderMixin")) {
            assertFalse(plugin.shouldApplyMixin("", "rip.antimatter.mixin.shaderoptions." + hook), hook);
        }
    }

    @Test
    void telemetrySlotTracksOnlyTheShaderAddon(@TempDir Path dir) throws Exception {
        var ctor = VanillaTitle.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        Nav nav = new Nav(ctor.newInstance(), dir);
        nav.openFromTitle("options");
        var options = new Nav.OptionsMain(nav);
        var mods = java.nio.file.Files.createDirectories(dir.resolve("mods"));
        java.nio.file.Files.createFile(mods.resolve("antimatter-shaders-extra-1.0.jar"));
        var original = options.telemetrySlot(150, null);
        original.press.accept(original);
        assertEquals("options.telemetry", nav.queuedClick);
        java.nio.file.Files.createFile(mods.resolve("antimatter-shaders-1.21.1-0.1.0-dev.jar"));
        assertEquals("Shader Packs...", options.telemetrySlot(150, null).label.get());
        var old = NavScreens.parse(List.of(Instant.SCREENS_HEADER, "mods",
                "options\t0\t0\t0\t150\t20\t-\t-\tbutton\tfalse\t\tShader Packs...\tShader Packs..."),
                new TreeSet<>());
        assertFalse(NavVideo.packs(nav, old));
    }

    @Test
    void rejectMissingHeaderOlderFormatAndChangedMods() {
        var mods = new TreeSet<>(List.of("antimatter-shaders"));
        assertThrows(NavScreens.Mismatch.class, () -> NavScreens.parse(List.of(MODS), mods));
        assertThrows(NavScreens.Mismatch.class, () -> NavScreens.parse(List.of("screens\t3", MODS), mods));
        assertThrows(NavScreens.Mismatch.class, () -> NavScreens.parse(List.of(Instant.SCREENS_HEADER, MODS), new TreeSet<>()));
    }

    @Test
    void shaderUpgradeRetiresOldMenuAndKeepsQueuedTabAndPackLinks(@TempDir Path dir) throws Exception {
        var rec = NavScreens.parse(List.of(Instant.SCREENS_HEADER, MODS,
                "options\t0\t0\t0\t150\t20\t-\t-\tbutton\ttrue\t\tantimatter_shaders.button\tShader Packs...",
                "options\t1\t0\t0\t150\t20\t-\t-\tbutton\ttrue\t\tAntimatter...\tAntimatter...",
                "options\t2\t0\t0\t150\t20\t-\t-\tbutton\ttrue\t\toptions.video\tVideo Settings...",
                "video\t0\t0\t150\tbutton\ttrue\t\tantimatter_shaders.button\tPaquetes de shaders...",
                "video\t0\t1\t150\tbutton\ttrue\t\tother.key\tShader Packs...",
                "video\t1\t0\t310\tbutton\tfalse\t\tAntimatter...\tAntimatter...",
                "video\t2\t0\t310\tbutton\ttrue\t\tAntimatter...\tAntimatter..."),
                new TreeSet<>(List.of("antimatter-shaders")));
        assertEquals(List.of("options.video"), rec.options.stream().map(NavScreens.Item::key).toList());
        assertEquals(1, rec.video.size());
        assertEquals("other.key", rec.video.getFirst().getFirst().key());
        assertQueued(dir, rec);
        assertQueued(dir, null);
    }

    private static void assertQueued(Path dir, NavScreens rec) throws Exception {
        // No game assets are needed for this literal button and the title stays off screen.
        var ctor = VanillaTitle.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        Nav nav = new Nav(ctor.newInstance(), dir);
        nav.openFromTitle("options");
        NavVideo video = new NavVideo(nav, rec);
        nav.push(video);
        video.layout(640, 360);
        // Presets: a heading, four buttons over two rows and a line about them; then a heading and four rows of what everybody knows.
        assertEquals(9 + (rec == null ? 0 : 1), video.list.entries.size());
        assertEquals(List.of("Basic"), video.tabs().stream().filter(b -> !b.active).map(b -> b.label.get()).toList(), "opens on the first page");
        // With GUI Scale on Auto: all of it fits on monitors of 1080 and of 1440 lines.
        for (int[] size : new int[][]{{480, 270}, {512, 288}, {427, 240}}) {
            video.layout(size[0], size[1]);
            int rows = 7 + (rec == null ? 0 : 1);
            assertEquals(rows, video.list.entries.size());
            if (rec != null) continue; // a mod's own row takes its place first
            assertTrue(video.list.rowTop(rows - 1) + 20 <= video.list.bottom(), size[1] + " lines");
            assertEquals(0, video.list.maxScroll(), size[1] + " lines");
        }
        video.layout(640, 360);
        // The presets come first, over two rows. A click in the upper or the lower half chooses.
        int first = rec == null ? 1 : 2;
        assertEquals(Goal.DEFAULT, nav.goal(), "a new player");
        for (int half = 0; half < 2; half++) {
            var buttons = video.list.entries.get(first + half).children;
            assertEquals(4, buttons.size());
            for (var b : buttons) b.x = b.y = 0;
            assertTrue(buttons.get(0).click(5, 5, 0));
            assertEquals(Goal.FPS, nav.videoEdits.get(Goal.KEY));
            assertTrue(buttons.get(2).click(5, 5, 0));
            assertEquals(Goal.GRAPHICS, nav.videoEdits.get(Goal.KEY));
            assertTrue(buttons.get(3).click(5, 5, 0));
            assertEquals(Goal.CUSTOM, nav.videoEdits.get(Goal.KEY));
            assertNull(nav.videoEdits.get(Goal.FROM_KEY), "a click brings back the own settings");
        }
        // A setting of the preset that is changed after it: Custom, and the game is told what came first.
        nav.opts.set("particles", "1");
        nav.goal(Goal.DEFAULT);
        nav.opts.set("gamma", "1.0");
        nav.videoEdits.put("terrain.distantLand", "true");
        assertEquals(Goal.DEFAULT, nav.goal(), "belongs to no preset");
        nav.opts.set("renderDistance", "9");
        assertEquals(Goal.CUSTOM, nav.goal());
        assertEquals(Goal.DEFAULT, nav.videoEdits.get(Goal.FROM_KEY));
        assertEquals("renderDistance", nav.videoEdits.get(Goal.AFTER_KEY));
        nav.videoEdits.put("render.scale", "false");
        nav.goal();
        assertEquals("render.scale,renderDistance", nav.videoEdits.get(Goal.AFTER_KEY));
        locks(nav, video);
        for (String on : new String[]{"true", "false"}) {
            nav.videoEdits.put("terrain.distantLand", on);
            nav.videoEdits.put("land.distance", "256");
            for (String goal : Goal.ALL) {
                nav.goal(goal);
                assertEquals(goal, nav.goal(), "Distant Land belongs to no preset");
                assertEquals(on, nav.videoEdits.get("terrain.distantLand"));
                assertEquals("256", nav.videoEdits.get("land.distance"));
            }
        }
        nav.goal(Goal.FPS);
        assertEquals(Goal.FPS, nav.goal());
        assertNull(nav.videoEdits.get(Goal.AFTER_KEY));
        nav.videoEdits.clear();
        assertEquals(rec != null, video.packs());
        NavUi.Button fps = inList(video, "Show FPS");
        assertEquals("Show FPS: Off", fps.label.get());
        fps.press.accept(fps);
        assertEquals("fps", nav.videoEdits.get("hud.fps"));
        assertEquals("Show FPS: FPS", fps.label.get());
        fps.press.accept(fps);
        assertEquals("performance", nav.videoEdits.get("hud.fps"));
        assertEquals("Show FPS: Stats", fps.label.get());
        fps.press.accept(fps);
        assertEquals("off", nav.videoEdits.get("hud.fps"));
        if (rec != null) {
            NavUi.Button packs = inList(video, "Shader Packs...");
            packs.press.accept(packs);
            assertEquals("options/video", nav.queuedPath);
            assertEquals("click", nav.queuedAction);
            assertEquals("Shader Packs...", nav.queuedClick);
        }
        for (String page : VideoTabs.NAMES) assertNotNull(button(video, page));
        button(video, "Graphics").press.accept(null);
        assertEquals(VideoPages.GRAPHICS, video.view().tab());
        // Quality, (Shader Packs,) Culling: a heading each, then the controls in pairs
        assertEquals(rec == null ? 8 : 11, video.list.entries.size());
        // (a recorded row of another mod comes first and keeps its own layout)
        assertTrue(video.list.entries.stream().skip(rec == null ? 0 : 1)
                        .allMatch(e -> e.children.size() == 2 || e.children.getFirst().w == 310), "no half width row on its own");
        var controls = video.list.entries.stream().flatMap(e -> e.children.stream()).toList();
        NavUi.Button leaves = controls.stream().filter(w -> w instanceof NavUi.Button b && b.label.get().startsWith("Leaf Culling"))
                .map(NavUi.Button.class::cast).findFirst().orElseThrow();
        leaves.press.accept(leaves);
        assertEquals("false", nav.videoEdits.get("terrain.leafCull"));
        assertFalse(controls.stream().anyMatch(w -> w instanceof NavUi.Button b && b.label.get().startsWith("Frame Generation")));
        button(video, "Display").press.accept(null);
        assertEquals(7 + (rec == null ? 0 : 1), video.list.entries.size(), "three headings, and a row below each, two below the last");
        assertNotNull(inList(video, "Anti-Aliasing"));
        assertNotNull(inList(video, "Render Scale"));
        button(video, "Effects & GUI").press.accept(null);
        assertEquals(15 + (rec == null ? 0 : 1), video.list.entries.size());
        var pair = video.list.entries.get(rec == null ? 9 : 10).children;
        assertEquals(2, pair.size());
        var blur = assertInstanceOf(NavUi.Slider.class, pair.getFirst());
        assertEquals("Inventory Blur: Off", blur.label.get());
        assertEquals(150, blur.w);
        var dim = assertInstanceOf(NavUi.Slider.class, pair.getLast());
        assertEquals(150, dim.w);
        assertEquals("Inventory Dimming: Default", dim.label.get());
        assertEquals(.5, dim.value.getAsDouble());
        dim.set.accept(0);
        assertEquals("Inventory Dimming: Off", dim.label.get());
        dim.set.accept(1);
        assertEquals("100", nav.videoEdits.get("inventory.dimming"));
        assertFalse(nav.videoEdits.containsKey("inventory.blur"));
        // Menus: a heading, the look (two switches), its color, the loading screen and its fade, the inventory, the blur. On Screen: a heading, place and size of the overlay, the two indicators, the star in the player list and Discord
        assertEquals("Zoom: Off", ((NavUi.Button) video.list.entries.get(rec == null ? 4 : 5).children.getFirst()).label.get());
        var gui = video.list.entries.stream().skip(rec == null ? 5 : 6).toList();
        assertEquals(List.of(1, 2, 1, 2, 2, 1, 1, 2, 2, 2), gui.stream().map(e -> e.children.size()).toList());
        assertEquals(ColorRow.WIDTH, gui.get(2).children.getFirst().w);
        assertEquals("Loading Screen: Antimatter", assertInstanceOf(NavUi.Button.class, gui.get(3).children.getFirst()).label.get());
        assertTrue(gui.get(7).children.stream().allMatch(w -> w.w == 150));
        assertTrue(gui.stream().flatMap(e -> e.children.stream()).noneMatch(w -> w instanceof NavUi.Button b && b.label.get().startsWith("Frame Graph")), "the graph belongs to the performance overlay");
        // the color: a ready one, then one that is typed
        NavUi.W color = gui.get(2).children.getFirst();
        assertTrue(color.click(color.x + 72 + 17 * 2 + 4, color.y + 10, 0));
        assertEquals("4D94FF", nav.videoEdits.get(Tint.KEY));
        assertTrue(color.click(color.x + 300, color.y + 10, 0));
        "ff8800".codePoints().forEach(video::chr);
        assertEquals("FF8800", nav.videoEdits.get(Tint.KEY));
        assertEquals("", nav.videoView().query());
        video.click(1, 1, 0);
        Tint.set(Tint.WHITE);
        var search = video.widgets.stream().filter(NavUi.EditBox.class::isInstance).map(NavUi.EditBox.class::cast).findFirst().orElseThrow();
        search.focused = true;
        "pacing.framesInFlight".codePoints().forEach(video::chr);
        assertEquals("pacing.framesInFlight", nav.videoView().query());
        assertEquals(2, video.list.entries.size(), "the name of the page, and what was found on it");
        button(video, "Advanced").press.accept(null);
        assertEquals("", nav.videoView().query());
        assertEquals(VideoPages.ADVANCED, nav.videoView().tab());
        var advanced = video.list.entries.stream().flatMap(e -> e.children.stream()).toList();
        assertTrue(advanced.stream().anyMatch(w -> w instanceof NavUi.Button b && b.label.get().startsWith("Frame Generation")));
        assertTrue(advanced.stream().noneMatch(w -> w instanceof NavUi.Button b && b.label.get().startsWith("Shader Upscaling")), "nobody knows the graphics here, so it is not known to be faster");
        // the footer: only Done
        assertEquals(1, video.widgets.stream().filter(w -> w instanceof NavUi.Button && w.y > 300).count());
        for (NavUi.W w : video.widgets) assertFalse(w instanceof NavUi.Button b && b.label.get().startsWith("Defaults"));
    }

    /** Best Graphics in the early menu: what is changed is locked and the preset stays. The game gets the names, and what was given back. */
    private static void locks(Nav nav, NavVideo video) {
        nav.videoEdits.clear();
        nav.goal(Goal.GRAPHICS);
        video.layout(640, 360);
        nav.opts.set("renderDistance", "11");
        nav.videoEdits.put("render.scale", "true");
        nav.videoEdits.put(HardwareDefaults.SCALE_MODE_KEY, "75");
        nav.videoEdits.put("land.detail", "high");
        assertEquals(Goal.GRAPHICS, nav.goal());
        assertEquals("land.detail,render.scale,renderDistance", nav.videoEdits.get(Goal.LOCK_KEY));
        assertNull(nav.videoEdits.get(Goal.FROM_KEY));
        nav.videoEdits.put("land.detail", "auto");
        nav.goal();
        assertFalse(nav.locked("land.detail"), "it finds it out by itself again");
        assertEquals("land.detail", nav.videoEdits.get(Goal.UNLOCK_KEY));
        // The lock behind a control: the same width together, and a click on it changes no value.
        var distance = video.list.entries.stream().flatMap(e -> e.children.stream()).filter(w -> w instanceof NavVideo.Kept k && k.key.equals("renderDistance")).findFirst().orElseThrow();
        distance.x = distance.y = 0;
        assertEquals(150, distance.w);
        assertEquals(Goal.LOCKED, ((NavVideo.Kept) distance).control.w);
        assertTrue(distance.click(145, 5, 0));
        assertFalse(nav.locked("renderDistance"));
        assertEquals("11", nav.opts.get("renderDistance", ""));
        assertEquals(Goal.GRAPHICS, nav.goal());
        assertFalse(nav.locked("renderDistance"), "its value is no change of now");
        assertTrue(distance.click(145, 5, 0));
        assertTrue(nav.locked("renderDistance"));
        nav.goal(Goal.DEFAULT);
        video.layout(640, 360);
        assertTrue(video.list.entries.stream().flatMap(e -> e.children.stream()).noneMatch(w -> w instanceof NavVideo.Kept), "only Best Graphics has locks");
        nav.videoEdits.clear();
        nav.locks().clear();
    }

    private static NavUi.Button inList(NavVideo video, String text) {
        return video.list.entries.stream().flatMap(e -> e.children.stream()).filter(w -> w instanceof NavUi.Button b && b.label.get().startsWith(text)).map(NavUi.Button.class::cast).reduce((x, y) -> y).orElseThrow(); // the last: a mod's own rows come first
    }

    private static NavUi.Button button(NavVideo video, String text) {
        return video.widgets.stream().filter(w -> w instanceof NavUi.Button b && b.label.get().equals(text))
                .map(NavUi.Button.class::cast).findFirst().orElseThrow();
    }

    @Test
    void earlySwitchesUseTheSameDefaultsAsTheGame() {
        for (var f : rip.antimatter.core.Feature.values()) {
            if (List.of("frame.generation", "render.scale", "terrain.fogCull", "terrain.leafCull", "terrain.occlusion", "render.entityCull", "terrain.farTerrain", "terrain.distantLand", "cosmetics.tabStar", "ui.discord", "ui.loadingFade", "render.antiAlias").contains(f.id)) continue;
            var o = NavVideo.CATALOG.stream().filter(row -> row.key().equals(f.id)).findFirst().orElseThrow();
            assertEquals(Boolean.toString(f.defaultOn), o.initial(), f.id);
        }
    }
}
