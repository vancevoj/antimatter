package ee.vance.antimatter.core;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Other performance mods do not stop the game, and every start names them. */
class RivalsTest {
    @Test
    void theLoaderLetsThemIn() throws Exception {
        assertFalse(Files.readString(Path.of("src/main/resources/META-INF/neoforge.mods.toml")).contains("incompatible"));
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
