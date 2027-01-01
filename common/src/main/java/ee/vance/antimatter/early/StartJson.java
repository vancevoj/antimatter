package ee.vance.antimatter.early;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads small JSON files into maps, lists, texts, numbers (Double) and Booleans. The game's own reader takes longer to start than the whole first picture. */
final class StartJson {
    private final String s;
    private int i;

    private StartJson(String s) {
        this.s = s;
    }

    static Object parse(String text) {
        try {
            StartJson j = new StartJson(text);
            return j.value();
        } catch (RuntimeException broken) {
            return null;
        }
    }

    /** Follows names (of maps) from o. Null when one is missing. */
    static Object at(Object o, String... names) {
        for (String n : names) o = o instanceof Map<?, ?> m ? m.get(n) : null;
        return o;
    }

    static int number(Object o, int def) {
        return o instanceof Double d ? d.intValue() : def;
    }

    private void space() {
        while (i < s.length() && (s.charAt(i) <= ' ' || s.charAt(i) == '\uFEFF')) i++;
    }

    private Object value() {
        space();
        char c = s.charAt(i);
        if (c == '{') {
            Map<String, Object> m = new LinkedHashMap<>();
            i++;
            for (space(); s.charAt(i) != '}'; space()) {
                String k = string();
                space();
                i++; // :
                m.put(k, value());
                space();
                if (s.charAt(i) == ',') {
                    i++;
                    space();
                }
            }
            i++;
            return m;
        }
        if (c == '[') {
            List<Object> l = new ArrayList<>();
            i++;
            for (space(); s.charAt(i) != ']'; space()) {
                l.add(value());
                space();
                if (s.charAt(i) == ',') i++;
            }
            i++;
            return l;
        }
        if (c == '"') return string();
        int a = i;
        while (i < s.length() && ",]}".indexOf(s.charAt(i)) < 0 && s.charAt(i) > ' ') i++;
        String w = s.substring(a, i);
        return switch (w) {
            case "true" -> true;
            case "false" -> false;
            case "null" -> null;
            default -> Double.valueOf(w);
        };
    }

    private String string() {
        int a = ++i;
        while (s.charAt(i) != '"') i += s.charAt(i) == '\\' ? 2 : 1;
        return plain(s.substring(a, i++));
    }

    /** What stands between the quotes, without the backslashes. */
    static String plain(String t) {
        if (t.indexOf('\\') < 0) return t;
        StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c != '\\' || i + 1 == t.length()) {
                b.append(c);
                continue;
            }
            switch (c = t.charAt(++i)) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'r' -> b.append('\r');
                case 'b' -> b.append('\b');
                case 'f' -> b.append('\f');
                case 'u' -> {
                    b.append((char) Integer.parseInt(t.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                default -> b.append(c);
            }
        }
        return b.toString();
    }
}
