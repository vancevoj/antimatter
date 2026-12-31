package ee.vance.antimatter.platform;

import ee.vance.antimatter.core.Log;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names of Minecraft's classes and members that our code and our lists keep as text. The build writes Fabric's own names
 * (loader/tool/Strings), which every player's game has. In a mod developer's workshop the game runs with readable names:
 * Fabric's build tool renames our classes and patches there, but no text. Those are translated here, with the list of names that tool
 * puts next to the game.
 */
public final class Here {
    private static final Pattern NAME = Pattern.compile("(?:net[./]minecraft|com[./]mojang)[\\w./$]+|(?:field|method|comp)_\\d+");
    /** Fabric's names (classes with slashes; members are unique) to those of this game. Null: this game has Fabric's names. */
    private static final Map<String, String> NAMES = read();
    private static final Map<String, String> SEEN = new ConcurrentHashMap<>();

    private Here() {
    }

    public static String names(String text) {
        return NAMES == null ? text : SEEN.computeIfAbsent(text, t -> translate(t, NAMES));
    }

    static String translate(String text, Map<String, String> names) {
        return NAME.matcher(text).replaceAll(m -> {
            String n = m.group(), slashed = n.replace('.', '/');
            String whole = names.get(slashed);
            if (whole != null) return Matcher.quoteReplacement(n.indexOf('/') < 0 ? whole.replace('/', '.') : whole);
            // "net.minecraft.Foo.bar" and "net/minecraft/Foo.class": the class is the longest part that is one
            for (int i = slashed.length(); (i = Math.max(slashed.lastIndexOf('/', i - 1), slashed.lastIndexOf('$', i - 1))) > 0; ) {
                String to = names.get(slashed.substring(0, i));
                if (to != null) return Matcher.quoteReplacement((n.indexOf('/') < 0 ? to.replace('/', '.') : to) + n.substring(i));
            }
            return Matcher.quoteReplacement(n);
        });
    }

    private static Map<String, String> read() {
        if (FabricLoader.getInstance().getAllMods().isEmpty()) return null;
        String here = FabricLoader.getInstance().getMappingResolver().getCurrentRuntimeNamespace();
        if (here.equals("intermediary") || here.equals("official")) return null;
        try (var in = FabricLoader.class.getClassLoader().getResourceAsStream("mappings/mappings.tiny")) {
            if (in == null) throw new IOException("mappings/mappings.tiny is not there");
            Map<String, String> names = parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), here);
            Log.info("Development environment: " + names.size() + " names translated from intermediary to " + here);
            return names;
        } catch (IOException | RuntimeException e) {
            Log.warn("Development environment with " + here + " names, but the list of names is unreadable, so Antimatter will not start: " + e);
            return null;
        }
    }

    /** The second form of Fabric's lists: a head with the kinds of names, then "c", "f" and "m" lines, the names behind each other. */
    static Map<String, String> parse(BufferedReader in, String to) throws IOException {
        String head = in.readLine();
        List<String> kinds = head == null ? List.of() : List.of(head.split("\t"));
        if (!kinds.contains("intermediary") || !kinds.contains(to) || !kinds.get(0).equals("tiny")) throw new IOException("unknown head: " + head);
        int from = kinds.indexOf("intermediary") - 3, target = kinds.indexOf(to) - 3;
        Map<String, String> names = new HashMap<>();
        for (String l; (l = in.readLine()) != null; ) {
            boolean type = l.startsWith("c\t");
            if (!type && !l.startsWith("\tf\t") && !l.startsWith("\tm\t")) continue;
            String[] p = l.split("\t", -1);
            int first = type ? 1 : 3; // a member has a tab and its form in front
            if (first + Math.max(from, target) >= p.length) continue;
            String a = p[first + from], b = p[first + target];
            if (!a.isEmpty() && !b.isEmpty() && !a.equals(b)) names.put(a, b);
        }
        return names;
    }
}
