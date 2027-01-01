package rip.antimatter.core;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Other performance mods do not stop the game, and every start names them. */
class RivalsTest {
    @Test
    void theLoaderLetsThemIn() throws Exception {
        int refused = 0;
        for (String entry : Files.readString(Path.of("src/main/resources/META-INF/neoforge.mods.toml")).split("\\[\\[dependencies")) {
            if (!entry.contains("incompatible")) continue;
            refused++;
            assertTrue(entry.contains("modId = \"antimatter_shaders\"") && entry.contains("versionRange = \"(,"), "only the own add-on, and only when it is too old: " + entry);
        }
        assertEquals(1, refused);
    }

    @Test
    void theyAreNamedWithTheirNamesMostExpensiveFirst() {
        var found = Rivals.in(Set.of("minecraft", "antimatter", "lithium", "jei", "iris", "sodium", "ferritecore"));
        assertEquals(List.of("Sodium", "Iris", "Lithium"), found.stream().map(Rivals.Rival::name).toList());
    }

    /** What they save a large pack needs: taken out for Antimatter, ATM10 did not fit into its memory any more. */
    @Test
    void whatSavesMemoryMayStay() {
        assertEquals(List.of(), Rivals.in(Set.of("ferritecore", "modernfix")));
    }

    @Test
    void otherModsAreNoRivals() {
        assertEquals(List.of(), Rivals.in(Set.of("minecraft", "neoforge", "antimatter", "antimatter_shaders", "fabric-api", "jei", "particle_core", "krypton")));
        assertEquals(List.of(), Rivals.in(null));
    }

    @Test
    void everyJobHasItsWords() throws Exception {
        String lang = Files.readString(Path.of("src/main/resources/assets/antimatter/lang/en_us.json"));
        for (Rivals.Job j : Rivals.Job.values()) assertTrue(lang.contains('"' + j.key() + "\": \"%s: "), j.key());
        for (String k : new String[]{"title", "one", "many", "more", "chat", "chatMany", "folder"}) assertTrue(lang.contains("\"antimatter.rivals." + k + "\""), k);
    }
}
