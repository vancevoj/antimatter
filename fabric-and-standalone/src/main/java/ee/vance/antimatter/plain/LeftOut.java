package ee.vance.antimatter.plain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Features this version of Minecraft does not have yet: always off, and not in the settings. The build writes the list. */
public final class LeftOut {
    private static final Set<Feature> ALL = EnumSet.noneOf(Feature.class);
    private static final Set<String> NUMBERS = new java.util.HashSet<>();

    static {
        try (InputStream in = LeftOut.class.getResourceAsStream("/antimatter-left-out.txt")) {
            Set<String> ids = in == null ? Set.of() : Set.of(new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n"));
            for (Feature f : Feature.values()) if (ids.contains(f.id)) ALL.add(f);
            NUMBERS.addAll(ids);
        } catch (Exception e) {
            Log.warn("The list of left out features is unreadable: " + e);
        }
    }

    private LeftOut() {
    }

    /** A copy that can grow: the features that are off for the session from the start. */
    public static Set<Feature> blocked() {
        return EnumSet.copyOf(ALL);
    }

    /** Every feature this version has. */
    public static List<Feature> here() {
        List<Feature> out = new ArrayList<>(List.of(Feature.values()));
        out.removeAll(ALL);
        return out;
    }
}
