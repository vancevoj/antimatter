package ee.vance.antimatter.early;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The early screens' resource pack order against the game's, measured on a real modpack (first client reload): Default
 * Options' list, the options after a reset, and Resource Pack
 * Overrides with bare and with file ids.
 */
class ResourcePacksTest {
    private static final Set<String> FOLDER = Set.of("BigPack", "FreshAnimations_v1.9.2.zip", "tconjeidark.zip");
    private static final String DEFAULTS = "[\"vanilla\",\"programmer_art\",\"fabric\",\"mod_resources\",\"moonlight:merged_pack\","
            + "\"file/FreshAnimations_v1.9.2.zip\",\"file/BigPack\"]";

    /** BigPack's config as it ships: bare names. */
    private static final String BIGPACK_RPO = """
            {"1": ["BigPack"], "$$1": {"force_compatible": true, "required": true, "default_position": "TOP", "fixed_position": true},
             "2": ["FreshAnimations_v1.9.2.zip"], "$$2": {"force_compatible": true, "required": true, "fixed_position": true}}""";

    private static JsonObject rpo(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static List<String> order(String options, String overrides) {
        return ResourcePacks.order(options, overrides == null ? null : rpo(overrides), FOLDER::contains);
    }

    /** Default Options' list: game order ..., file/FreshAnimations, file/BigPack, quark-emote-pack (BigPack above). */
    @Test
    void defaultOptionsList() {
        assertEquals(List.of("BigPack", "FreshAnimations_v1.9.2.zip"), order(DEFAULTS, BIGPACK_RPO));
        assertEquals(List.of("BigPack", "FreshAnimations_v1.9.2.zip"), order(DEFAULTS, null));
    }

    /** options.txt without the packs: the bare ids force nothing, the game loads neither (runs A-his, B-his). */
    @Test
    void bareOverrideIdsForceNothing() {
        assertEquals(List.of(), order("[\"fabric\"]", BIGPACK_RPO));
        assertEquals(List.of(), order("[]", BIGPACK_RPO));
    }

    /** The same config with file ids: the game adds both, FreshAnimations on top (runs A-fileids2, B-fileids). */
    @Test
    void fileOverrideIdsAreForcedInConfigOrder() {
        String fileIds = BIGPACK_RPO.replace("\"BigPack\"", "\"file/BigPack\"")
                .replace("\"FreshAnimations_v1.9.2.zip\"", "\"file/FreshAnimations_v1.9.2.zip\"");
        assertEquals(List.of("FreshAnimations_v1.9.2.zip", "BigPack"), order("[\"fabric\"]", fileIds));
    }

    /** A bare name in options.txt is the folder pack when no built-in pack has that id (Options.loadSelectedResourcePacks). */
    @Test
    void bareOptionsNameIsTheFolderPack() {
        assertEquals(List.of("BigPack", "tconjeidark.zip"), order("[\"vanilla\",\"tconjeidark.zip\",\"BigPack\",\"fabric\"]", null));
    }

    /** A pack the overrides name but neither require nor the player selected stays off, whatever its position. */
    @Test
    void unselectedOptionalPackStaysOff() {
        assertEquals(List.of("BigPack"), order("[\"file/BigPack\"]",
                "{\"1\": [\"file/tconjeidark.zip\"], \"$$1\": {\"default_position\": \"TOP\"}}"));
    }

    @Test
    void unreadableInputsGiveThePlayersPacksOrNothing() {
        assertEquals(List.of(), order("not json", null));
        assertEquals(List.of("BigPack"), order("[\"file/BigPack\"]", "{\"1\": [\"file/x\"], \"$$1\": {\"required\": \"maybe\"}}"));
    }
}
