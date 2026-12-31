package ee.vance.antimatter.early;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Which resource packs the early screens read before the game's own files: the folder and zip packs in options.txt's
 * {@code resourcePacks} list, plus the packs a modpack forces on with Resource Pack Overrides
 * ({@code config/resourcepackoverrides.json}). Built-in packs (vanilla, mod resources) are the game's own files and come
 * after these. Mods' own assets are not read.
 */
final class ResourcePacks {
    private ResourcePacks() {
    }

    /** Pack folder or zip names under {@code resourcepacks/}, highest priority first. */
    static List<String> order(Path game, String optionsList) {
        Path dir = game.resolve("resourcepacks");
        JsonObject overrides = null;
        try {
            Path cfg = game.resolve("config").resolve("resourcepackoverrides.json");
            if (Files.isRegularFile(cfg)) {
                overrides = JsonParser.parseString(Files.readString(cfg)).getAsJsonObject().getAsJsonObject("pack_overrides");
            }
        } catch (Exception ignored) {
            // no overrides
        }
        return order(optionsList, overrides, name -> !name.contains(":") && !name.contains("/") && Files.exists(dir.resolve(name)));
    }

    /**
     * The order itself. {@code isFolderPack} says whether a bare name in options.txt is a pack under resourcepacks/:
     * the game selects "file/" + name when no built-in pack has that id ({@code Options.loadSelectedResourcePacks}).
     * Resource Pack Overrides ids match only exactly ("file/BigPack"; a bare "BigPack" forces nothing [measured]).
     */
    static List<String> order(String optionsList, JsonObject overrides, Predicate<String> isFolderPack) {
        List<String> bottomUp = new ArrayList<>();
        try {
            if (optionsList != null && !optionsList.isBlank()) {
                for (JsonElement e : JsonParser.parseString(optionsList).getAsJsonArray()) {
                    String id = e.getAsString();
                    String name = id.startsWith("file/") ? id.substring("file/".length()) : isFolderPack.test(id) ? id : null;
                    if (name != null && !bottomUp.contains(name)) {
                        bottomUp.add(name);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // unreadable list: no player packs
        }
        try {
            if (overrides != null) {
                for (Map.Entry<String, JsonElement> e : overrides.entrySet()) {
                    if (e.getKey().startsWith("$$") || !e.getValue().isJsonArray()) {
                        continue;
                    }
                    JsonElement o = overrides.get("$$" + e.getKey());
                    JsonObject opts = o != null && o.isJsonObject() ? o.getAsJsonObject() : new JsonObject();
                    boolean required = opts.has("required") && opts.get("required").getAsBoolean();
                    String position = opts.has("default_position") ? opts.get("default_position").getAsString() : "";
                    for (JsonElement n : e.getValue().getAsJsonArray()) {
                        String id = n.getAsString();
                        if (!id.startsWith("file/")) {
                            continue;
                        }
                        String name = id.substring("file/".length());
                        boolean selected = bottomUp.contains(name);
                        if (!selected && !required) {
                            continue;
                        }
                        // In config order, each pack placed goes above the ones placed before it: with file ids,
                        // the large test modpack's config puts FreshAnimations (required) above the large test modpack (required, TOP) [measured].
                        if ("BOTTOM".equalsIgnoreCase(position)) {
                            bottomUp.remove(name);
                            bottomUp.add(0, name);
                        } else if (!selected || "TOP".equalsIgnoreCase(position)) {
                            bottomUp.remove(name);
                            bottomUp.add(name);
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // malformed overrides: the player's packs only
        }
        List<String> out = new ArrayList<>(bottomUp.size());
        for (int i = bottomUp.size() - 1; i >= 0; i--) {
            out.add(bottomUp.get(i));
        }
        return out;
    }
}
