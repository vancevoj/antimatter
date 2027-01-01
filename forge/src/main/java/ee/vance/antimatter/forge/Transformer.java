package ee.vance.antimatter.forge;

import ee.vance.antimatter.core.*;
import ee.vance.antimatter.install.*;
import net.minecraft.launchwrapper.*;
import net.minecraftforge.fml.common.asm.transformers.deobf.FMLDeobfuscatingRemapper;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

import java.io.*;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Applies Antimatter's patches while the game's classes load. Mixin and ASM come along under names of our own (tool/Relocate), so other mods
 * may bring theirs in any version. A class that cannot be patched keeps its old bytes and the features that needed it are off.
 */
public final class Transformer implements IClassTransformer {
    private static final LaunchClassLoader LOADER = (LaunchClassLoader) Transformer.class.getClassLoader();
    /** While the bytes of a class are only looked at, we stay out of the row of transformers. */
    private static final ThreadLocal<Boolean> LOOKING = new ThreadLocal<Boolean>();

    private Rules rules;
    private Redirect redirect;
    private Swaps swaps;
    private volatile IMixinTransformer mixin;
    private MixinEnvironment environment;
    private volatile boolean broken;

    private static boolean forgeClass(String name) {
        return name.startsWith("net.minecraftforge.") || name.startsWith("net.minecraftforge.fml.");
    }

    @Override public byte[] transform(String name, String transformed, byte[] b) {
        if (transformed == null || LOOKING.get() != null || broken) return b;
        boolean game = transformed.startsWith("net.minecraft.client.") || transformed.equals("net.minecraft.util.ScreenShotHelper")
                || transformed.equals("net.minecraft.realms.RealmsSliderButton") || transformed.equals("net.minecraft.realms.RealmsEditBox");
        boolean forge = transformed.startsWith("net.minecraftforge.client.")
                || transformed.startsWith("net.minecraftforge.fml.client.") && !transformed.startsWith("net.minecraftforge.fml.client.SplashProgress");
        // Never inspect or redirect a mod, a server class or a library.
        if (!game && !forge) return b;
        try {
            if (mixin == null) {
                if (!game) return b;
                start();
                if (broken) return b;
            }
            if (b == null) return game ? mixin.generateClass(environment, transformed) : null;
            if (game) {
                String path = transformed.replace('.', '/');
                byte[] r = rules.apply(path, b);
                if (r != null) b = r;
                b = mixin.transformClassBytes(name, transformed, b);
                r = swaps == null ? null : swaps.apply(path, b);
                if (r != null) b = r;
            }
            if (redirect != null) {
                // Forge's splash inherits the game's text drawing on its own context.
                if (transformed.equals("net.minecraft.client.gui.FontRenderer")
                        || transformed.startsWith("net.minecraft.client.renderer.GlStateManager"))
                    b = FontCalls.separate(b);
                byte[] r = redirect.apply(b);
                if (r != null) b = r;
            }
        } catch (Throwable t) {
            failed(transformed, t);
        }
        return b;
    }

    private synchronized void start() throws Exception {
        if (mixin != null || broken) return;
        // LaunchWrapper exposes transformer names, but no target list. A second core plugin
        // could change a renderer after us. Decide before loading any interdependent patches.
        for (IClassTransformer t : LOADER.getTransformers()) {
            String name = t.getClass().getName();
            if (name.startsWith("$wrapper.")) name = name.substring("$wrapper.".length());
            if (forgeClass(name) || name.startsWith("net.minecraft.launchwrapper.")
                    || name.equals(Transformer.class.getName())) continue;
            broken = true;
            Log.info("Leaving the client unchanged because another class transformer is active.");
            return;
        }
        rules = new Rules(Arrays.asList(new String(read("antimatter-rules.txt"), "UTF-8").split("\n")));
        if (Feature.GL.on()) redirect = new Redirect(read("ee/vance/antimatter/gl/GL.class"));
        if (Feature.GARBAGE.on()) swaps = new Swaps(Arrays.asList(new String(read("antimatter-swaps.txt"), "UTF-8").split("\n")));
        PatchService.source = new PatchService.Source() {
            @Override public byte[] get(String name) { return look(name); }
        };
        MixinBootstrap.init();
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.CLIENT);
        IMixinTransformer m = PatchService.factory().createTransformer();
        com.llamalad7.mixinextras.MixinExtrasBootstrap.init();
        Mixins.addConfiguration("antimatter.mixins.json");
        Method phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
        phase.setAccessible(true);
        phase.invoke(null, MixinEnvironment.Phase.INIT);
        phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
        environment = MixinEnvironment.getCurrentEnvironment();
        mixin = m;
    }

    /** Disable the group of a patch that did not fit. */
    private void failed(String name, Throwable t) {
        Feature f = null;
        for (Throwable c = t; c != null && f == null; c = c.getCause()) {
            String s = String.valueOf(c.getMessage());
            int i = s.indexOf("mixin.");
            for (Feature x : Feature.values()) if (i >= 0 && s.contains("." + x.group + ".")) f = x;
        }
        if (f == null) {
            broken = mixin == null;
            Log.error("Antimatter could not start its patches (" + name + ")", t);
            return;
        }
        for (Feature x : Feature.values()) if (x.group.equals(f.group)) Guard.fail(x, "patching " + name, t);
    }

    private static byte[] read(String file) throws IOException {
        InputStream in = Transformer.class.getClassLoader().getResourceAsStream(file);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        try {
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        } finally {
            in.close();
        }
        return o.toByteArray();
    }

    /** A class as it is when it reaches us, without loading it: Mixin wants to know its supers and members. */
    private byte[] look(String internal) {
        Boolean before = LOOKING.get();
        LOOKING.set(true);
        try {
            String dotted = internal.replace('/', '.');
            if (!dotted.startsWith("net.minecraft.")) {
                if (dotted.startsWith("ee.vance.antimatter.") || forgeClass(dotted)
                        || dotted.startsWith("java.") || dotted.startsWith("javax.") || dotted.startsWith("org.lwjgl.")
                        || dotted.startsWith("com.google.") || dotted.startsWith("com.mojang.") || dotted.startsWith("org.apache.")
                        || dotted.startsWith("io.netty.")) return LOADER.getClassBytes(dotted);
                return null;
            }
            String real = FMLDeobfuscatingRemapper.INSTANCE.unmap(internal).replace('/', '.');
            byte[] b = LOADER.getClassBytes(real);
            if (b == null) return null;
            for (IClassTransformer t : LOADER.getTransformers()) {
                String n = t.getClass().getName();
                if (!forgeClass(n) && !n.startsWith("net.minecraft.launchwrapper.")) continue;
                byte[] x = t.transform(real, dotted, b);
                if (x != null) b = x;
            }
            byte[] r = rules.apply(internal, b);
            return r != null ? r : b;
        } catch (IOException e) {
            return null;
        } finally {
            if (before == null) LOOKING.remove();
        }
    }
}
