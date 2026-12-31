package antimatter.build;

import groovy.json.JsonSlurper;

import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Reads and writes the small descriptions in the jars. */
final class Json {
    private Json() {
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> read(Path file) {
        return (Map<String, Object>) new JsonSlurper().parseText(Tools.read(file));
    }

    static String write(Object o) {
        StringBuilder to = new StringBuilder();
        write(o, to, "\n");
        return to.toString();
    }

    /** Preserve the inline Mixin configuration format in the standalone installer. */
    static String compact(Object o) {
        return write(o).replaceAll(",\\n +", ", ").replaceAll("\\n *", "");
    }

    private static void write(Object o, StringBuilder to, String line) {
        if (o instanceof Map<?, ?> m) {
            to.append('{');
            for (Iterator<? extends Map.Entry<?, ?>> i = m.entrySet().iterator(); i.hasNext(); ) {
                Map.Entry<?, ?> e = i.next();
                to.append(line).append(' ');
                text(e.getKey().toString(), to);
                to.append(": ");
                write(e.getValue(), to, line + " ");
                if (i.hasNext()) to.append(',');
            }
            to.append(m.isEmpty() ? "" : line).append('}');
        } else if (o instanceof List<?> l) {
            to.append('[');
            for (int i = 0; i < l.size(); i++) {
                to.append(i > 0 ? "," : "").append(line).append(' ');
                write(l.get(i), to, line + " ");
            }
            to.append(l.isEmpty() ? "" : line).append(']');
        } else if (o instanceof CharSequence s) text(s, to);
        else to.append(o);
    }

    private static void text(CharSequence s, StringBuilder to) {
        to.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"', '\\' -> to.append('\\').append(c);
                case '\n' -> to.append("\\n");
                case '\t' -> to.append("\\t");
                case '\r' -> to.append("\\r");
                default -> {
                    if (c < ' ' || c > '~') to.append(String.format("\\u%04x", (int) c));
                    else to.append(c);
                }
            }
        }
        to.append('"');
    }
}
