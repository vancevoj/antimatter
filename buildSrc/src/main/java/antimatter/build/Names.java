package antimatter.build;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Builds the name table from MCP, then resolves the access and enum rules in the same namespaces. */
final class Names {
    enum Target { MCP, FORGE, CLIENT }

    private static final Pattern TYPE = Pattern.compile("L([^;]+);");
    private final Map<String, String> classes = new LinkedHashMap<>();
    private final Map<String, String> original = new HashMap<>();
    private final Map<String, List<Member>> members = new HashMap<>();
    private final Map<String, String> readable = new HashMap<>();

    private record Member(String kind, String signature, String game, String forge, String mcp) {}

    Names(List<String> archives, Downloads downloads, Path mcp, String fields) {
        Set<String> wanted = Set.of("fields.csv", "methods.csv", "params.csv", "joined.srg", "joined.exc", "exceptor.json");
        for (String archive : archives) {
            String name = archive.substring(archive.lastIndexOf('/') + 1).replace(".zip", ".jar");
            Path path = downloads.get(Downloads.FORGE + "/" + archive, "mcp/" + name, null);
            Jar.each(path, wanted::contains, (n, data) -> Tools.write(mcp.resolve(n), data));
        }
        for (String file : List.of("fields.csv", "methods.csv")) {
            for (String line : Tools.lines(mcp.resolve(file))) {
                String[] p = line.split(",", 3);
                if (p.length >= 2) readable.put(p[0], p[1]);
            }
        }
        // The SRG file omits field types. Use only fields present in the actual client.
        Map<String, String> types = new HashMap<>();
        fields.lines().forEach(line -> {
            int last = line.lastIndexOf(' ');
            if (last > 0) types.put(line.substring(0, last), line.substring(last + 1));
        });
        for (String line : Tools.lines(mcp.resolve("joined.srg"))) {
            String[] p = line.split(" ");
            switch (p[0]) {
                case "CL:" -> {
                    classes.put(p[1], p[2]);
                    original.put(p[2], p[1]);
                }
                case "FD:" -> {
                    int split = p[1].lastIndexOf('/');
                    String type = types.get(p[1].substring(0, split) + " " + p[1].substring(split + 1));
                    if (type != null) member("f", p[1], type, p[2]);
                }
                case "MD:" -> member("m", p[1], p[2], p[3]);
            }
        }
        if (classes.isEmpty() || members.isEmpty()) throw new IllegalStateException("Missing client mappings");
    }

    private void member(String kind, String from, String signature, String to) {
        int slash = from.lastIndexOf('/');
        String forge = to.substring(to.lastIndexOf('/') + 1);
        members.computeIfAbsent(from.substring(0, slash), k -> new ArrayList<>())
                .add(new Member(kind, signature, from.substring(slash + 1), forge, readable.getOrDefault(forge, forge)));
    }

    Path write(Path path) {
        StringBuilder text = new StringBuilder("tiny\t2\t0\tobf\tsrg\tmcp\n");
        classes.forEach((game, name) -> {
            text.append("c\t").append(game).append('\t').append(name).append('\t').append(name).append('\n');
            for (Member m : members.getOrDefault(game, List.of())) {
                text.append('\t').append(m.kind).append('\t').append(m.signature).append('\t').append(m.game)
                        .append('\t').append(m.forge).append('\t').append(m.mcp).append('\n');
            }
        });
        return Tools.write(path, text.toString());
    }

    private String name(String key, Target target) {
        String game = original.get(key);
        if (game == null) throw new IllegalArgumentException("Unknown Minecraft class " + key);
        return target == Target.CLIENT ? game : key;
    }

    private String signature(String game, Target target) {
        if (target == Target.CLIENT) return game;
        return TYPE.matcher(game).replaceAll(hit -> java.util.regex.Matcher.quoteReplacement(
                "L" + classes.getOrDefault(hit.group(1), hit.group(1)) + ";"));
    }

    String rules(Path path, Target target) {
        StringBuilder text = new StringBuilder();
        for (String line : Tools.lines(path)) {
            String rule = line.split("#", 2)[0].trim();
            if (rule.isEmpty()) continue;
            String[] words = rule.split("\\s+");
            String owner = name(words[0], target);
            text.append(owner).append("|c|||").append(List.of(words).contains("+") ? "+" : "").append('\n');
            for (int i = 1; i < words.length; i++) {
                String word = words[i];
                if (word.equals("+")) continue;
                if (word.equals("*")) text.append(owner).append("|m|<init>||\n");
                String key = word.startsWith("+") ? word.substring(1) : word;
                boolean found = false;
                for (Member m : members.getOrDefault(original.get(words[0]), List.of())) {
                    if (!key.equals("*") && !key.equals(m.mcp) && !key.equals(m.mcp + signature(m.signature, Target.MCP))) continue;
                    String value = switch (target) {
                        case MCP -> m.mcp;
                        case FORGE -> m.forge;
                        case CLIENT -> m.game;
                    };
                    text.append(owner).append('|').append(m.kind).append('|').append(value).append('|')
                            .append(signature(m.signature, target)).append('|').append(word.startsWith("+") ? "+" : "").append('\n');
                    found = true;
                }
                if (!found) throw new IllegalArgumentException("Unmatched access rule " + rule);
            }
        }
        return text.toString();
    }

    String swaps(Path path, Target target) {
        StringBuilder text = new StringBuilder();
        for (String key : classes.values()) {
            if (key.startsWith("net/minecraft/client/renderer/") || key.startsWith("net/minecraft/client/particle/")
                    || key.startsWith("net/minecraft/client/model/")) text.append("client ").append(name(key, target)).append('\n');
        }
        for (String line : Tools.lines(path)) {
            if (line.isBlank()) continue;
            String[] p = line.split("\\s+");
            text.append(name(p[0], target)).append(' ').append(p[1]).append(' ').append(p[2]).append('\n');
        }
        return text.toString();
    }
}
