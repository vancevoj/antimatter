package rip.antimatter.early;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Antimatter's own words in the language of the game, before the game has loaded and in it.
 *
 * <p>The language files hold two kinds of entries: the usual ones by their key, and those of texts that stand in the code, by the English
 * text itself. A number in such a text is a "#" in the file, so one entry covers all numbers. Without an entry a text stays English. A
 * language file is for all countries with that language: es_es for es_mx and es_ar as well.
 */
public final class Say {
    private static final Map<String, String> FILES = Collections.singletonMap("es", "es_es");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*"), SENTENCE = Pattern.compile("(?<=[.!?]) +");
    private static final int MOST = 8192;
    private static final String APART = "   /   ";

    private static final class Words {
        final Map<String, String> byKey, byEnglish, said = new ConcurrentHashMap<>();

        Words(Map<String, String> byKey, Map<String, String> byEnglish) {
            this.byKey = byKey;
            this.byEnglish = byEnglish;
        }
    }

    /** null: English. */
    private static volatile Words words;
    private static String code = "en_us";
    private static final List<String> ROOTS = new CopyOnWriteArrayList<>(Old.list("/assets/antimatter/lang/"));
    private static final List<Class<?>> OWNERS = new CopyOnWriteArrayList<>(Old.<Class<?>>list(Say.class));

    private Say() {
    }

    /** An add-on has words of its own. */
    public static synchronized void more(Class<?> owner, String root) {
        if (ROOTS.contains(root)) return;
        OWNERS.add(owner);
        ROOTS.add(root);
        load();
    }

    /** The game's language, as in options.txt. */
    public static synchronized void language(String chosen) {
        if (chosen == null || chosen.equals(code)) return;
        code = chosen;
        load();
    }

    private static void load() {
        String file = FILES.get(code.split("_")[0]);
        if (file == null) {
            words = null;
            return;
        }
        Map<String, String> byKey = new HashMap<>(), byEnglish = new HashMap<>();
        for (int i = 0; i < ROOTS.size(); i++) {
            String root = ROOTS.get(i);
            if (i == 0 && Say.class.getResource(root + file + ".json") == null) root = "/antimatter-lang/"; // before NeoForge has the mod itself
            Map<String, String> english = read(OWNERS.get(i), root + "en_us.json"), mine = read(OWNERS.get(i), root + file + ".json");
            byKey.putAll(mine);
            // A text that stands in the code is meant exactly so, and what an add-on calls by the same word changes nothing here.
            Map<String, String> found = new HashMap<>();
            mine.forEach((k, v) -> { if (english.containsKey(k)) found.put(english.get(k), v); });
            mine.forEach((k, v) -> { if (!english.containsKey(k)) found.put(k, v); });
            found.forEach(byEnglish::putIfAbsent);
        }
        words = byKey.isEmpty() ? null : new Words(byKey, byEnglish);
    }

    private static Map<String, String> read(Class<?> owner, String path) {
        Map<String, String> out = new HashMap<>();
        try (InputStream in = owner.getResourceAsStream(path)) {
            if (in != null) for (Map.Entry<String, JsonElement> e : new JsonParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()) out.put(e.getKey(), e.getValue().getAsString());
        } catch (java.io.IOException | RuntimeException broken) {
            return Collections.emptyMap();
        }
        return out;
    }

    /** For the game's own list of texts: what its language has of Antimatter's. Empty when the game finds it by itself. */
    public static Map<String, String> byKey() {
        Words w = words;
        return w == null || FILES.containsValue(code) ? Collections.emptyMap() : w.byKey;
    }

    /** An English text of Antimatter in the language of the game. */
    public static String t(String english) {
        Words w = words;
        if (w == null || english == null || english.isEmpty()) return english;
        String s = w.said.get(english);
        if (s != null) return s;
        if (w.said.size() > MOST) w.said.clear(); // numbers that change all the time
        s = find(w, english);
        if (s == null) s = english;
        w.said.put(english, s);
        return s;
    }

    /** The same with a part put in for every "{}", in their order. */
    public static String t(String english, Object... parts) {
        StringBuilder out = new StringBuilder(t(english));
        int at = 0;
        for (Object p : parts) {
            int i = out.indexOf("{}", at);
            if (i < 0) break;
            out.replace(i, i + 2, String.valueOf(p));
            at = i + String.valueOf(p).length();
        }
        return out.toString();
    }

    private static String find(Words w, String s) {
        String whole = one(w, s);
        if (whole != null) return whole;
        if (s.startsWith("* ")) return with("* ", find(w, s.substring(2)), "");
        int line = s.indexOf('\n');
        if (line >= 0) return pair(w, s.substring(0, line), "\n", s.substring(line + 1));
        int slash = s.indexOf(APART);
        if (slash > 0) return pair(w, s.substring(0, slash), APART, s.substring(slash + APART.length()));
        int colon = s.indexOf(": ");
        if (colon > 0) {
            String name = one(w, s.substring(0, colon)), value = find(w, s.substring(colon + 2));
            if (name != null) return name + ": " + (value == null ? s.substring(colon + 2) : value);
        }
        int open = s.indexOf(" (");
        if (open > 0 && s.endsWith(")")) {
            String before = one(w, s.substring(0, open));
            if (before != null) {
                String inside = find(w, s.substring(open + 2, s.length() - 1));
                return before + " (" + (inside == null ? s.substring(open + 2, s.length() - 1) : inside) + ")";
            }
        }
        Matcher end = SENTENCE.matcher(s);
        if (end.find()) return pair(w, s.substring(0, end.start()), " ", s.substring(end.end()));
        return null;
    }

    private static String with(String before, String s, String after) {
        return s == null ? null : before + s + after;
    }

    private static String pair(Words w, String a, String between, String b) {
        String x = a.isEmpty() ? null : find(w, a), y = b.isEmpty() ? null : find(w, b);
        return x == null && y == null ? null : (x == null ? a : x) + between + (y == null ? b : y);
    }

    /** One entry, its numbers filled in again in the same order. */
    private static String one(Words w, String s) {
        String exact = w.byEnglish.get(s);
        if (exact != null) return exact;
        Matcher m = NUMBER.matcher(s);
        if (!m.find()) return null;
        String form = w.byEnglish.get(m.replaceAll("#"));
        if (form == null) return null;
        StringBuilder out = new StringBuilder();
        m.reset();
        for (int i = 0; i < form.length(); i++) {
            char c = form.charAt(i);
            if (c == '#' && m.find()) out.append(m.group());
            else out.append(c);
        }
        return out.toString();
    }
}
