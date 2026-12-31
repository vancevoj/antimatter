package ee.vance.antimatter.client;

import com.google.gson.JsonParser;
import ee.vance.antimatter.core.Feature;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The settings screen's groups: each covers some features, and no opt-in feature hides in one. */
class SettingsAreasTest {
    @Test
    void playerFacingLabelsAndHelp() throws Exception {
        var text = JsonParser.parseString(Files.readString(Path.of(
                "src/main/resources/assets/antimatter/lang/en_us.json"))).getAsJsonObject();
        for (Feature f : Feature.values()) {
            if (SettingsScreen.Area.of(f) != null) {
                assertTrue(text.has("antimatter.setting." + f.id), f.id);
            }
        }
        for (String key : text.keySet()) {
            if (!key.startsWith("antimatter.setting.")) continue;
            String help = key.replace("antimatter.setting.", "antimatter.help.");
            assertTrue(text.has(help), key);
            String description = text.get(help).getAsString();
            assertFalse(description.isBlank(), key);
            assertTrue(description.length() <= 100, key);
        }
    }

    @Test
    void everyAreaHasMembersAndNoOptInFeature() {
        Map<String, String> byArea = new TreeMap<>();
        for (SettingsScreen.Area a : SettingsScreen.Area.values()) {
            if (a == SettingsScreen.Area.TUNING) continue;
            assertFalse(a.members().isEmpty(), a.title);
            for (Feature f : a.members()) {
                assertFalse(!f.defaultOn || f.tier == Feature.Tier.T3, f.id);
                byArea.merge(a.title, f.id, (x, y) -> x + " " + y);
            }
        }
        byArea.forEach((k, v) -> System.out.println(k + ": " + v));
    }
}
