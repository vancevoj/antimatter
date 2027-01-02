package rip.antimatter.bench;

import com.google.gson.JsonPrimitive;

/** What the player writes about a run. It goes into the report as the player wrote it, without anything that is no text. */
final class Feedback {
    static final int MOST = 1000;

    private Feedback() {
    }

    static String clean(String words) {
        StringBuilder out = new StringBuilder();
        words.replace("\r\n", "\n").codePoints().filter(c -> c == '\n' || !Character.isISOControl(c) && Character.getType(c) != Character.SURROGATE && Character.getType(c) != Character.FORMAT)
                .forEach(out::appendCodePoint);
        String s = out.toString().strip();
        return s.length() <= MOST ? s : s.substring(0, Character.isHighSurrogate(s.charAt(MOST - 1)) ? MOST - 1 : MOST);
    }

    /** The report with it at the end; without words the report stays as it is. */
    static String into(String report, String words) {
        String s = clean(words);
        int end = report.lastIndexOf('}');
        return s.isEmpty() || end < 0 ? report : report.substring(0, end) + ",\"feedback\":" + new JsonPrimitive(s) + report.substring(end);
    }
}
