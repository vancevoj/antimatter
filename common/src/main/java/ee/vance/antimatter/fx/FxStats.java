package ee.vance.antimatter.fx;

import java.util.ArrayList;
import java.util.List;

/** {@code /antimatter fx}: counters of the particle and text fast paths. */
public final class FxStats {
    private FxStats() {
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add(ParticleCollide.stats());
        out.add(ParticleLight.stats());
        out.add(TagBatch.stats());
        out.add(RadixSort.stats());
        out.add(TextLayout.stats());
        out.add(WeatherCache.stats());
        out.add(SkyColor.stats());
        out.add(Clouds.stats());
        out.add(ee.vance.antimatter.hud.Vignette.stats());
        out.add(ee.vance.antimatter.frame.WindowClear.stats());
        out.add(VisualOrder.stats());
        return out;
    }
}
