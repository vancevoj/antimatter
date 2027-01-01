package ee.vance.antimatter.core;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;

import java.nio.file.Paths;
import java.util.*;

/** Decides for Mixin which patches the game gets: the ones of every feature that is on. */
public final class Patches implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) { Config.load(Paths.get(System.getProperty("antimatter.gameDir", ".")).resolve("config")); }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        String rest = mixin.substring(mixin.indexOf(".mixin.") + 7);
        int i = rest.indexOf('.');
        return i < 0 || Feature.group(rest.substring(0, i));
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode c, String mixin, IMixinInfo info) { }
    @Override public void postApply(String target, ClassNode c, String mixin, IMixinInfo info) { }
}
