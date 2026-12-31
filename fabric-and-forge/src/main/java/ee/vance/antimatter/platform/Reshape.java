package ee.vance.antimatter.platform;

import ee.vance.antimatter.install.Augment;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The version's {@code Shape} works on Mojang's names; a loader's game has others. The class is translated, changed and
 * translated back, with a table of just what those few classes mention (loader/tool/Pairs writes it).
 */
final class Reshape {
    private final Map<String, String> toNamed = new HashMap<>(), toRunning = new HashMap<>();
    /** Running member name to Mojang's (running names are unique), and "owner name desc" in Mojang's names to the running one. */
    private final Map<String, String> membersNamed = new HashMap<>(), membersRunning = new HashMap<>();

    /** Null when this version of Minecraft needs none of it. */
    static Reshape read() {
        try (var in = Reshape.class.getResourceAsStream("/antimatter-shape.txt")) {
            if (in == null) return null;
            Reshape r = new Reshape();
            for (String l : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                String[] p = l.split(" ");
                if (p[0].equals("c")) {
                    r.toNamed.put(p[2], p[1]);
                    r.toRunning.put(p[1], p[2]);
                } else {
                    r.membersNamed.put(p[4], p[2]);
                    r.membersRunning.put(p[1] + " " + p[2] + " " + p[3], p[4]);
                }
            }
            return r;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private final Remapper named = new Remapper() {
        @Override public String map(String c) { return toNamed.get(c); }
        @Override public String mapFieldName(String o, String n, String d) { return membersNamed.getOrDefault(n, n); }
        @Override public String mapRecordComponentName(String o, String n, String d) { return membersNamed.getOrDefault(n, n); }
        @Override public String mapMethodName(String o, String n, String d) { return membersNamed.getOrDefault(n, n); }
        @Override public String mapInvokeDynamicMethodName(String n, String d) { return membersNamed.getOrDefault(n, n); }
    };

    private final Remapper running = new Remapper() {
        @Override public String map(String c) { return toRunning.get(c); }
        private String member(String o, String n, String d) { return membersRunning.getOrDefault(o + " " + n + " " + d, n); }
        @Override public String mapFieldName(String o, String n, String d) { return member(o, n, d); }
        @Override public String mapRecordComponentName(String o, String n, String d) { return member(o, n, d); }
        @Override public String mapMethodName(String o, String n, String d) { return member(o, n, d); }
        @Override public String mapInvokeDynamicMethodName(String n, String d) { return member("*", n, d); }
    };

    void change(ClassNode node) {
        if (!Augment.shaped(toNamed.getOrDefault(node.name, node.name))) return;
        ClassNode there = new ClassNode(), back = new ClassNode();
        node.accept(new ClassRemapper(there, named));
        Augment.shape(there);
        there.accept(new ClassRemapper(back, running));
        copy(back, node);
    }

    /** Antimatter's own class of that name, where it brings one. */
    static void replace(ClassNode node) {
        try (var in = Reshape.class.getResourceAsStream("/antimatter-game/" + node.name + ".bin")) {
            if (in == null) return;
            ClassNode own = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(own, ClassReader.EXPAND_FRAMES);
            copy(own, node);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The lists stay the same objects: Mixin holds on to them. */
    private static <T> void refill(java.util.List<T> to, java.util.List<T> from) {
        to.clear();
        to.addAll(from);
    }

    /** The method object Mixin knows already, with the new contents: it keeps the constructors and their lists of instructions. */
    private static MethodNode same(ClassNode c, MethodNode now) {
        for (MethodNode old : c.methods) {
            if (!old.name.equals(now.name) || !old.desc.equals(now.desc)) continue;
            old.access = now.access;
            old.signature = now.signature;
            old.exceptions = now.exceptions;
            old.parameters = now.parameters;
            old.visibleAnnotations = now.visibleAnnotations;
            old.invisibleAnnotations = now.invisibleAnnotations;
            old.visibleParameterAnnotations = now.visibleParameterAnnotations;
            old.invisibleParameterAnnotations = now.invisibleParameterAnnotations;
            old.instructions.clear();
            old.instructions.add(now.instructions);
            old.tryCatchBlocks = now.tryCatchBlocks;
            old.localVariables = now.localVariables;
            old.maxStack = now.maxStack;
            old.maxLocals = now.maxLocals;
            return old;
        }
        return now;
    }

    private static void copy(ClassNode from, ClassNode to) {
        to.version = from.version;
        to.access = from.access;
        to.signature = from.signature;
        to.superName = from.superName;
        refill(to.interfaces, from.interfaces);
        to.sourceFile = from.sourceFile;
        to.sourceDebug = from.sourceDebug;
        to.outerClass = from.outerClass;
        to.outerMethod = from.outerMethod;
        to.outerMethodDesc = from.outerMethodDesc;
        to.visibleAnnotations = from.visibleAnnotations;
        to.invisibleAnnotations = from.invisibleAnnotations;
        refill(to.innerClasses, from.innerClasses);
        to.nestHostClass = from.nestHostClass;
        to.nestMembers = from.nestMembers;
        to.permittedSubclasses = from.permittedSubclasses;
        to.recordComponents = from.recordComponents;
        refill(to.fields, from.fields);
        refill(to.methods, from.methods.stream().map(m -> same(to, m)).toList());
    }
}
