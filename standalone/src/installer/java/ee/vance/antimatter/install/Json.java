package ee.vance.antimatter.install;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Just enough JSON for the launcher's files: keeps the order and everything it does not know. */
final class Json {
    private final String s;
    private int i;

    private Json(String s) { this.s = s; }

    static Object read(String text) {
        Json j = new Json(text);
        Object v = j.value();
        j.space();
        if (j.i != text.length()) throw j.bad();
        return v;
    }

    @SuppressWarnings("unchecked") static Map<String, Object> object(Object o) { return (Map<String, Object>) o; }
    @SuppressWarnings("unchecked") static List<Object> list(Object o) { return (List<Object>) o; }

    private IllegalArgumentException bad() { return new IllegalArgumentException("not valid JSON at character " + i); }

    private void space() { while (i < s.length() && (s.charAt(i) <= ' ' || s.charAt(i) == '\uFEFF')) i++; }

    private char next() {
        space();
        if (i >= s.length()) throw bad();
        return s.charAt(i);
    }

    private Object value() {
        char c = next();
        if (c == '{') {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            i++;
            if (next() == '}') { i++; return m; }
            while (true) {
                if (next() != '"') throw bad();
                String k = text();
                if (next() != ':') throw bad();
                i++;
                m.put(k, value());
                char e = next();
                i++;
                if (e == '}') return m;
                if (e != ',') throw bad();
            }
        }
        if (c == '[') {
            List<Object> l = new ArrayList<Object>();
            i++;
            if (next() == ']') { i++; return l; }
            while (true) {
                l.add(value());
                char e = next();
                i++;
                if (e == ']') return l;
                if (e != ',') throw bad();
            }
        }
        if (c == '"') return text();
        int from = i;
        while (i < s.length() && ",]} \r\n\t".indexOf(s.charAt(i)) < 0) i++;
        String w = s.substring(from, i);
        if (w.equals("true")) return Boolean.TRUE;
        if (w.equals("false")) return Boolean.FALSE;
        if (w.equals("null")) return null;
        return new Number(w);
    }

    /** Written back exactly as it was read. */
    static final class Number {
        final String text;
        Number(String text) { Double.parseDouble(text); this.text = text; }
        @Override public String toString() { return text; }
    }

    private String text() {
        StringBuilder b = new StringBuilder();
        for (i++; ; i++) {
            if (i >= s.length()) throw bad();
            char c = s.charAt(i);
            if (c == '"') { i++; return b.toString(); }
            if (c != '\\') { b.append(c); continue; }
            c = s.charAt(++i);
            switch (c) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u': b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; break;
                default: b.append(c);
            }
        }
    }

    static String write(Object o) {
        StringBuilder b = new StringBuilder();
        write(o, b, "\n");
        return b.append('\n').toString();
    }

    private static void write(Object o, StringBuilder b, String line) {
        String in = line + "  ";
        if (o instanceof Map) {
            boolean first = true;
            b.append('{');
            for (Map.Entry<String, Object> e : object(o).entrySet()) {
                b.append(first ? in : "," + in);
                quote(e.getKey(), b);
                b.append(": ");
                write(e.getValue(), b, in);
                first = false;
            }
            b.append(first ? "}" : line + "}");
        } else if (o instanceof List) {
            boolean first = true;
            b.append('[');
            for (Object v : list(o)) {
                b.append(first ? in : "," + in);
                write(v, b, in);
                first = false;
            }
            b.append(first ? "]" : line + "]");
        } else if (o instanceof String) {
            quote((String) o, b);
        } else {
            b.append(o);
        }
    }

    private static void quote(String t, StringBuilder b) {
        b.append('"');
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c < ' ') b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        b.append('"');
    }
}
