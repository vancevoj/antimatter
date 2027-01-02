package rip.antimatter.early;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Spanish is complete, and every text finds its translation. */
class SayTest {
    private static JsonObject file(String name) throws Exception {
        return JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/antimatter/lang/" + name + ".json"))).getAsJsonObject();
    }

    @BeforeEach
    void spanish() {
        Say.language("es_mx");
    }

    @AfterEach
    void english() {
        Say.language("en_us");
    }

    @Test
    void everyTextHasASpanishOne() throws Exception {
        JsonObject en = file("en_us"), es = file("es_es");
        var form = Pattern.compile("%(?:\\d\\$)?s|%%");
        for (String k : en.keySet()) {
            assertTrue(es.has(k), k);
            assertEquals(form.matcher(en.get(k).getAsString()).results().map(java.util.regex.MatchResult::group).sorted().toList(), form.matcher(es.get(k).getAsString()).results().map(java.util.regex.MatchResult::group).sorted().toList(), k);
        }
        for (String k : es.keySet()) {
            assertEquals(k.chars().filter(c -> c == '#').count(), es.get(k).getAsString().chars().filter(c -> c == '#').count(), k);
            assertEquals(k.split("\\{}", -1).length, es.get(k).getAsString().split("\\{}", -1).length, k);
        }
    }

    @Test
    void whatStandsInTheCodeIsTranslated() throws Exception {
        List<String> said = new ArrayList<>(VideoTabs.NAMES);
        said.addAll(VideoTabs.GROUPS);
        for (Class<?> c : List.of(VideoTabs.class, ColorRow.class, rip.antimatter.bench.Words.class)) for (var f : c.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || Modifier.isPrivate(f.getModifiers())) continue;
            f.setAccessible(true);
            if (f.getType() == String.class) said.add((String) f.get(null));
            if (f.getType() == String[].class) said.addAll(List.of((String[]) f.get(null)));
        }
        for (String goal : Goal.ALL) {
            said.add(Goal.name(goal));
            said.add(Goal.help(goal));
            said.add(Goal.line(goal, 0));
        }
        said.add(Goal.line(Goal.GRAPHICS, 1));
        said.add(Goal.line(Goal.GRAPHICS, 7));
        for (String key : VideoPages.page(VideoPages.BASIC)) if (VideoPages.help(key) != null) said.add(VideoPages.help(key));
        List<String> same = List.of("General", "Color", "Zoom", "Normal", "Shaders");
        List<String> missing = said.stream().filter(s -> s.contains(" ") || s.length() > 3).filter(s -> !same.contains(s) && Say.t(s).equals(s)).toList();
        assertEquals(List.of(), missing);
    }

    @Test
    void textsThatArePutTogether() {
        assertEquals("Mostrar FPS: Estad\u00edsticas", Say.t("Show FPS: Stats"));
        assertEquals("* Zoom: No", Say.t("* Zoom: Off"));
        assertEquals("Escala interna: Autom\u00e1tico (66%)", Say.t("Render Scale: Auto (66%)"));
        assertEquals("Tarda unos 5 minutos.\nLas pruebas con shaders necesitan Antimatter Shaders.", Say.t("This takes about 5 minutes.\nTests with shaders need Antimatter Shaders."));
        assertEquals("16.0 GB, 8 GB para Minecraft", Say.t("16.0 GB, 8 GB for Minecraft"));
        assertEquals("Predeterminado: S\u00ed   /   Reinicia para aplicar", Say.t("Default {}", Say.t("On")) + "   /   " + Say.t("Restart to apply"));
        assertEquals("Complementary Reimagined", Say.t("Complementary Reimagined"));
        assertEquals("Propio", Say.t("Custom"), "the word in the code, not that of an add-on");
        Say.language("en_us");
        assertEquals("Show FPS: Stats", Say.t("Show FPS: Stats"));
        assertEquals("Default On", Say.t("Default {}", "On"));
    }

    @Test
    void theGameGetsThemForEveryCountry() {
        assertEquals("Mostrar FPS", Say.byKey().get("antimatter.options.fpsOverlay"));
        Say.language("es_es");
        assertTrue(Say.byKey().isEmpty(), "the game reads this file itself");
        Say.language("de_de");
        assertTrue(Say.byKey().isEmpty());
    }
}
