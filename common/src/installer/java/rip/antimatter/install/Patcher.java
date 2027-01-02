package rip.antimatter.install;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

import java.io.*;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Applies Antimatter's patches to the player's own copy of Minecraft and writes the finished game jar. This runs once per version
 * and settings change on the player's PC; the game then starts like plain Minecraft, with no mod loader and nothing left to patch.
 */
public final class Patcher {
    private Patcher() {
    }

    /** --out game.jar --add antimatter.jar minecraft.jar */
    public static void main(String[] a) throws Exception {
        long t0 = System.nanoTime();
        Path out = null;
        List<Path> add = new ArrayList<Path>(), minecraft = new ArrayList<Path>();
        for (int i = 0; i < a.length; i++) {
            if (a[i].equals("--out")) out = Paths.get(a[++i]);
            else if (a[i].equals("--add")) add.add(Paths.get(a[++i]));
            else minecraft.add(Paths.get(a[i]));
        }
        final Map<String, byte[]> game = new LinkedHashMap<String, byte[]>(8192), files = new LinkedHashMap<String, byte[]>(8192), added = new LinkedHashMap<String, byte[]>(1024);
        for (Path p : minecraft) Jars.read(p, game, files);
        for (Path p : add) Jars.read(p, added, files);
        for (Iterator<String> i = added.keySet().iterator(); i.hasNext(); ) if (!keep(i.next())) i.remove(); // the tools stay behind
        Rules rules = new Rules(Arrays.asList(new String(files.get("antimatter-rules.txt"), "UTF-8").split("\n")));
        for (Map.Entry<String, byte[]> e : game.entrySet()) {
            byte[] b = rules.apply(e.getKey(), e.getValue());
            if (b != null) e.setValue(b);
        }
        final ClassLoader own = Patcher.class.getClassLoader();
        PatchService.source = new PatchService.Source() {
            @Override public byte[] get(String name) {
                byte[] b = game.get(name);
                if (b != null) return b;
                InputStream in = own.getResourceAsStream(name + ".class");
                try {
                    return in == null ? null : Jars.bytes(in);
                } catch (IOException e) {
                    return null;
                }
            }
        };
        rip.antimatter.core.Config.load(Paths.get(System.getProperty("antimatter.gameDir", ".")).resolve("config"));
        MixinBootstrap.init();
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.CLIENT);
        IMixinTransformer mixin = PatchService.factory.createTransformer();
        com.llamalad7.mixinextras.MixinExtrasBootstrap.init();
        Mixins.addConfiguration("antimatter.mixins.json");
        Method phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
        phase.setAccessible(true);
        phase.invoke(null, MixinEnvironment.Phase.INIT);
        phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
        MixinEnvironment env = MixinEnvironment.getCurrentEnvironment();

        // Every patch, before the first one fails: a list of all of them helps more than the first.
        Map<String, byte[]> done = new TreeMap<String, byte[]>();
        int failed = 0, patched = 0;
        for (Map.Entry<String, byte[]> e : game.entrySet()) {
            String dotted = e.getKey().replace('/', '.');
            try {
                byte[] b = mixin.transformClassBytes(dotted, dotted, e.getValue());
                if (b != e.getValue()) { done.put(e.getKey(), b); patched++; }
            } catch (Throwable t) {
                failed++;
                System.err.println("PATCH FAILED: " + dotted);
                for (Throwable c = t; c != null; c = c.getCause()) System.err.println("  " + c);
            }
        }
        // The game's OpenGL calls go through gl/GL, unless that is switched off.
        if (rip.antimatter.core.Feature.GL.on()) {
            Redirect gl = new Redirect(added.get("rip/antimatter/gl/GL"));
            for (String n : game.keySet()) {
                byte[] b = gl.apply(done.containsKey(n) ? done.get(n) : game.get(n));
                if (b != null) done.put(n, b);
            }
            System.out.println("OpenGL calls led through Antimatter: " + gl.changed + (gl.strangers.isEmpty() ? "" : ", not known: " + gl.strangers));
        }
        if (rip.antimatter.core.Feature.GARBAGE.on() && files.containsKey("antimatter-swaps.txt")) {
            Swaps swaps = new Swaps(Arrays.asList(new String(files.get("antimatter-swaps.txt"), "UTF-8").split("\n")));
            for (String n : game.keySet()) {
                byte[] b = swaps.apply(n, done.containsKey(n) ? done.get(n) : game.get(n));
                if (b != null) done.put(n, b);
            }
            System.out.println("Lists shared instead of copied: " + swaps.changed);
        }
        // Antimatter's own classes. Mixin finishes its accessor interfaces; the patch classes themselves are used up.
        for (Map.Entry<String, byte[]> e : added.entrySet()) {
            byte[] b = e.getValue();
            if (e.getKey().contains("/mixin/")) {
                ClassNode n = new ClassNode();
                new ClassReader(b).accept(n, ClassReader.SKIP_CODE);
                boolean patch = false;
                if (n.invisibleAnnotations != null) for (AnnotationNode x : n.invisibleAnnotations) patch |= x.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;");
                if (patch && (n.access & Opcodes.ACC_INTERFACE) == 0) continue;
                if (patch) {
                    String dotted = e.getKey().replace('/', '.');
                    try {
                        b = mixin.transformClassBytes(dotted, dotted, b);
                    } catch (org.spongepowered.asm.mixin.transformer.throwables.IllegalClassLoadError unused) {
                        continue; // its feature is switched off, so nothing asks for it
                    }
                }
            }
            done.put(e.getKey(), b);
        }
        Set<String> made = new LinkedHashSet<String>();
        for (Map.Entry<String, byte[]> e : com.llamalad7.mixinextras.utils.ClassGenUtils.getDefinitions().entrySet()) {
            String n = e.getKey().replace('.', '/');
            if (made.add(n)) done.put(n, e.getValue());
        }
        // Classes Mixin makes up on demand (argument holders, copies of a patch's inner classes): whatever the changed
        // classes and those made classes refer to and nobody has.
        Deque<byte[]> look = new ArrayDeque<byte[]>(done.values());
        while (!look.isEmpty()) {
            for (String ref : Swaps.references(look.poll())) {
                if (game.containsKey(ref) || made.contains(ref) || done.containsKey(ref) || own.getResource(ref + ".class") != null || ClassLoader.getSystemResource(ref + ".class") != null) continue;
                byte[] b = mixin.generateClass(env, ref.replace('/', '.'));
                if (b != null && made.add(ref)) {
                    done.put(ref, b);
                    look.add(b);
                }
            }
        }
        if (failed > 0) {
            System.err.println(failed + " classes could not be patched");
            System.exit(1);
        }
        files.put("antimatter-baked.txt", (rip.antimatter.core.Config.patchKey() + "\n").getBytes("UTF-8"));
        Path tmp = out.resolveSibling(out.getFileName() + ".part");
        ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)));
        try {
            z.setLevel(1);
            game.putAll(done);
            for (Map.Entry<String, byte[]> e : game.entrySet()) put(z, e.getKey() + ".class", e.getValue());
            for (Map.Entry<String, byte[]> e : files.entrySet()) if (!e.getKey().startsWith("META-INF/services/org.spongepowered")) put(z, e.getKey(), e.getValue());
        } finally {
            z.close();
        }
        Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        System.out.printf(Locale.ROOT, "Patched %d of Minecraft's %d classes (%d made) in %.1f s%n", patched, game.size(), made.size(), (System.nanoTime() - t0) / 1e9);
    }

    private static boolean keep(String n) {
        return n.startsWith("rip/antimatter/") && !n.startsWith("rip/antimatter/install/") && !n.startsWith("rip/antimatter/core/Patches") || n.startsWith("com/llamalad7/mixinextras/") || n.startsWith("org/spongepowered/asm/mixin/injection/callback/");
    }

    private static void put(ZipOutputStream z, String name, byte[] b) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTime(315550800000L);
        z.putNextEntry(e);
        z.write(b);
        z.closeEntry();
    }
}
