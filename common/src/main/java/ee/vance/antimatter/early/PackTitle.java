package ee.vance.antimatter.early;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;

/** The layout describes both the drawing and the clickable rectangles. */
final class PackTitle {
    private final FancyTitle layout;
    private final VanillaTitle assets;
    private final String fingerprint;
    private final boolean approved, loading;
    private Replayer replay;
    private boolean check, failed;

    static PackTitle find(Path game, VanillaTitle assets) {
        if (!FancyTitle.modPresent(game, "fancymenu")) return null;
        FancyTitle layout = FancyTitle.load(Instant.preferences, assets);
        if (layout == null) return null;
        return new PackTitle(layout, game, assets);
    }

    private PackTitle(FancyTitle layout, Path game, VanillaTitle assets) {
        this.layout = layout;
        this.assets = assets;
        String key = AddOnFile.loader() + " 1.20.1 " + new TreeMap<>(Instant.preferences);
        fingerprint = CustomMenus.fingerprint(key, game);
        var result = CustomMenus.read(Instant.dir());
        boolean verified = result != null && result.fingerprint().equals(fingerprint) && !"unknown".equals(fingerprint);
        approved = !layout.title.isEmpty() && (verified ? result.pass() : FancyTitle.analyze(game).isEmpty());
        loading = !layout.loading.isEmpty() && FancyTitle.analyzeLoading(game).isEmpty();
        check = !verified && !approved && !layout.title.isEmpty();
        if (check) Instant.log("Custom title waiting for a comparison with the real menu");
    }

    boolean interactive() { return !failed && approved && replay != null; }

    private static int hover(Scene scene, double x, double y) {
        for (int i = 0; i < scene.widgets.size(); i++) {
            Scene.Widget w = scene.widgets.get(i);
            if (!w.gone && x >= w.x && x < w.x + w.w && y >= w.y && y < w.y + w.h) return i;
        }
        return -1;
    }

    Scene.Widget button(double x, double y) {
        if (!interactive()) return null;
        Scene s = replay.scene();
        int at = hover(s, x * s.guiW / s.winW, y * s.guiH / s.winH);
        return at < 0 ? null : s.widgets.get(at);
    }

    private static Replayer.Params pose(Scene s, double x, double y) {
        Replayer.Params p = new Replayer.Params();
        p.mouseX = (float) (x * s.guiW / s.winW);
        p.mouseY = (float) (y * s.guiH / s.winH);
        p.frame = 1 + hover(s, p.mouseX, p.mouseY);
        p.millis = System.nanoTime() / 1_000_000;
        p.yaw = -Instant.spin;
        p.splash = s.splashes.isEmpty() ? -1 : 0;
        p.bar = Instant.bar;
        return p;
    }

    boolean draw(int target, int w, int h, int sw, int sh, double x, double y, Map<String, String> options) {
        if (failed || !approved && !loading) return false;
        Scene s = replay == null ? null : replay.scene();
        try {
            boolean dirty = assets.layoutChanged();
            if (dirty || s == null || s.fbW != w || s.fbH != h || s.winW != sw || s.winH != sh || s.langVersion != assets.langVersion()) {
                delete();
                s = approved ? layout.build(w, h, sw, sh, options) : layout.loading(w, h, sw, sh, options);
                if (s == null) {
                    failed = true;
                    return false;
                }
                replay = new Replayer(s);
                replay.init();
                Instant.log("Early layout ready with " + s.widgets.size() + " buttons");
            }
            replay.render(pose(s, x, y));
            replay.blitTo(target, w, h);
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            failed = true;
            Instant.log("Using the normal loading screen: " + unavailable);
            delete();
            return false;
        }
    }

    /** An unknown layout is only eligible on the next boot after a match, including button positions. */
    void compare(int target, int w, int h, int sw, int sh, double x, double y) {
        if (!check || w <= 0 || h <= 0 || sw <= 0 || sh <= 0) return;
        check = false;
        Replayer.Saved saved = new Replayer.Saved(16);
        Replayer test = null;
        try {
            Scene s = layout.build(w, h, sw, sh, Instant.preferences, true);
            if (s == null) return;
            ByteBuffer actual = Replayer.readPixels(target, w, h);
            test = new Replayer(s);
            test.init();
            test.render(pose(s, x, y));
            var masks = new ArrayList<int[]>();
            for (int[] r : s.animated) masks.add(new int[]{(int) (r[0] * s.guiScale) - 1, (int) (r[1] * s.guiScale) - 1,
                    (int) Math.ceil(r[2] * s.guiScale) + 1, (int) Math.ceil(r[3] * s.guiScale) + 1});
            var result = CustomMenus.compare(actual, Replayer.readPixels(test.framebuffer0(), w, h), w, h, 0, masks);
            CustomMenus.write(Instant.dir(), new CustomMenus.Verdict(fingerprint, result.pass(), result.summary()));
        } catch (RuntimeException | LinkageError unavailable) {
            Instant.log("Could not compare the custom menu: " + unavailable);
        } finally {
            try {
                if (test != null) test.delete();
            } finally {
                saved.restore();
            }
        }
    }

    void delete() {
        if (replay != null) replay.delete();
        replay = null;
    }
}
