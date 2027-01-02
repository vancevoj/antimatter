package rip.antimatter.forge;

import rip.antimatter.core.*;
import rip.antimatter.install.*;
import net.minecraft.launchwrapper.*;
import cpw.mods.fml.common.asm.transformers.deobf.FMLDeobfuscatingRemapper;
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
    private volatile boolean broken, paintMenu;
    private static ClassCache cache;
    static void report() { if (cache!=null) cache.report(); }

    private static boolean forgeClass(String name) {
        return name.startsWith("net.minecraftforge.") || name.startsWith("cpw.mods.fml.");
    }

    @Override public byte[] transform(String name, String transformed, byte[] b) {
        if (transformed == null || LOOKING.get() != null || broken) return b;
        if (paintMenu) paintMenu = rip.antimatter.early.Instant.pump();
        if (transformed.equals("cpw.mods.fml.common.toposort.ModSorter") && b!=null)
            return Order.patch(b);
        if (transformed.startsWith("cpw.mods.fml.client.SplashProgress$") && b != null)
            return SplashCalls.overlay(b);
        boolean game = transformed.startsWith("net.minecraft.server.integrated.")
                || transformed.equals("net.minecraft.block.BlockLeavesBase")
                || transformed.equals("net.minecraft.entity.Entity")
                || transformed.equals("net.minecraft.network.NetworkManager")
                || transformed.equals("net.minecraft.world.World")
                || transformed.equals("net.minecraft.util.ResourceLocation")
                || transformed.equals("net.minecraft.world.chunk.storage.ExtendedBlockStorage")
                || transformed.equals("net.minecraft.world.chunk.Chunk")
                || transformed.equals("net.minecraft.block.BlockDynamicLiquid")
                || transformed.equals("net.minecraft.world.WorldServer")
                || transformed.equals("net.minecraft.item.crafting.CraftingManager")
                || transformed.equals("net.minecraft.util.RegistryNamespaced")
                || transformed.equals("net.minecraft.world.gen.structure.MapGenStronghold")
                || transformed.equals("net.minecraft.world.biome.BiomeGenBase")
                || transformed.equals("net.minecraft.util.Timer")
                || transformed.equals("net.minecraft.world.gen.layer.IntCache")
                || transformed.equals("net.minecraft.block.BlockGrass")
                || transformed.equals("net.minecraft.block.BlockLeaves")
                || transformed.equals("net.minecraft.block.BlockLiquid")
                || transformed.startsWith("net.minecraft.client.") || transformed.equals("net.minecraft.util.ScreenShotHelper")
                || transformed.equals("net.minecraft.realms.RealmsSliderButton") || transformed.equals("net.minecraft.realms.RealmsEditBox");
        boolean forge = transformed.startsWith("net.minecraftforge.client.")
                || transformed.startsWith("cpw.mods.fml.client.") && !transformed.startsWith("cpw.mods.fml.client.SplashProgress");
        // Never inspect or redirect a mod, a server class or a library.
        if (!game && !forge) return b;
        try {
            if (mixin == null) {
                if (!game) return b;
                start();
                if (broken) return b;
            }
            if (b == null) return game ? mixin.generateClass(environment, transformed) : null;
            ClassCache.Entry entry=cache!=null && (!game || Patches.untouched(transformed))
                    ? cache.lookup(transformed,b) : null;
            if (entry!=null && entry.ready!=null) return entry.ready;
            if (game) {
                String path = transformed.replace('.', '/');
                byte[] r = rules.apply(path, b);
                if (r != null) b = r;
                if (!Feature.BOOT_PARALLEL.on() || !Patches.untouched(transformed))
                    b = mixin.transformClassBytes(name, transformed, b);
                r = swaps == null ? null : swaps.apply(path, b);
                if (r != null) b = r;
            }
            if (redirect != null) {
                // Forge's splash inherits the game's text drawing on its own context.
                if (transformed.equals("net.minecraft.client.gui.FontRenderer")
                        || transformed.startsWith("rip.antimatter.gl.Graphics"))
                    b = FontCalls.separate(b);
                byte[] r = redirect.apply(b);
                if (r != null) b = r;
            }
            if (transformed.equals("net.minecraftforge.client.ForgeHooksClient")) b=SplashCalls.overlay(b);
            if (transformed.equals("net.minecraftforge.client.GuiIngameForge")) b=TabNames.patch(b);
            if (Feature.EVENTS_COMPILED.on()) b=EventCalls.patch(b);
            if (entry!=null) entry.remember(b);
        } catch (Throwable t) {
            failed(transformed, t);
        }
        return b;
    }

    private static int dimension(java.util.Map<?, ?> settings, java.util.List<?> pending, String key, int fallback) {
        Object value = settings.get(key);
        // FML empties launchArgs when it passes the arguments to LaunchWrapper.
        int at = pending.indexOf(key);
        if (value == null && at >= 0 && at + 1 < pending.size()) value = pending.get(at + 1);
        if (value != null) {
            try {
                int size = Integer.parseInt(value.toString());
                if (size > 0) return size;
            } catch (NumberFormatException ignored) {}
        }
        return fallback;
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
        if (Feature.GL.on()) redirect = new Redirect(read("rip/antimatter/gl/GL.class"));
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
        cache=ClassCache.open();
        mixin = m;
        // Do not take ownership of the display unless the loading hooks can hand it back.
        Object launch = net.minecraft.launchwrapper.Launch.blackboard.get("launchArgs");
        java.util.Map<?, ?> settings = launch instanceof java.util.Map ? (java.util.Map<?, ?>) launch : java.util.Collections.emptyMap();
        Object passed = net.minecraft.launchwrapper.Launch.blackboard.get("ArgumentList");
        java.util.List<?> pending = passed instanceof java.util.List ? (java.util.List<?>) passed : java.util.Collections.emptyList();
        rip.antimatter.early.EarlyClick.configure(settings, pending);
        rip.antimatter.early.Instant.start(true, dimension(settings, pending, "--width", 854),
                dimension(settings, pending, "--height", 480), settings.containsKey("--fullscreen") || pending.contains("--fullscreen"));
        paintMenu = rip.antimatter.early.Instant.pump();
        rip.antimatter.early.ClassWarmup.start(LOADER::getClassBytes);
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
                if (dotted.startsWith("rip.antimatter.") || forgeClass(dotted)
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
