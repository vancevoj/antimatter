package rip.antimatter.core;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;

import java.nio.file.Paths;
import java.util.*;

/** Decides for Mixin which patches the game gets: the ones of every feature that is on. */
public final class Patches implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) { Config.load(Paths.get(System.getProperty("antimatter.mcDataDir", ".")).resolve("config")); }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        String rest = mixin.substring(mixin.indexOf(".mixin.") + 7);
        int i = rest.indexOf('.');
        return i < 0 || Feature.group(rest.substring(0, i));
    }
    private static volatile Set<String> targets;
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {
        HashSet<String> all=new HashSet<String>();
        for (String name:mine) all.add(name.replace('/','.'));
        for (String name:others) all.add(name.replace('/','.'));
        if (all.contains("net.minecraft.client.Minecraft")) targets=all;
    }
    public static boolean untouched(String name) {
        Set<String> known=targets;
        return known!=null && !known.contains(name);
    }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode c, String mixin, IMixinInfo info) { }
    @Override public void postApply(String target, ClassNode c, String mixin, IMixinInfo info) { }
}
