package ee.vance.antimatter.platform;

import ee.vance.antimatter.install.Augment;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * Before the patches of a class: opens the few members of Minecraft that Antimatter uses and adds its small interfaces.
 * On older versions it also puts Antimatter's own vertex classes in place and gives some classes their later outline.
 */
public final class RulesPlugin implements IMixinConfigPlugin {
    private Augment rules;
    private Reshape shapes;

    @Override
    public void onLoad(String mixinPackage) {
        if (org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().getSide() != org.spongepowered.asm.mixin.MixinEnvironment.Side.CLIENT) return;
        try (var in = RulesPlugin.class.getResourceAsStream("/antimatter-rules.txt")) {
            rules = new Augment(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().map(Here::names).toList());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        shapes = Reshape.read();
    }

    @Override
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        if (!Beside.on()) {
            Reshape.replace(node);
            if (shapes != null) shapes.change(node);
        }
        List<MethodNode> hidden = node.methods.stream().filter(m -> (m.access & Opcodes.ACC_PRIVATE) != 0).toList();
        rules.rules(node);
        for (MethodNode m : hidden) if ((m.access & Opcodes.ACC_PRIVATE) == 0) tell(node.name, m);
    }

    /**
     * Mixin read the class before us and still takes the method for a private one. When another mod's patch asks for its local variables, Mixin looks
     * for a method with the access it has now, finds none and ends the game ("Could not locate method metadata").
     */
    private static void tell(String owner, MethodNode m) {
        try {
            ClassInfo c = ClassInfo.forName(owner);
            ClassInfo.Method known = c == null ? null : c.findMethod(m.name, m.desc, ClassInfo.INCLUDE_ALL);
            if (known == null) return;
            var f = known.getClass().getSuperclass().getDeclaredField("modifiers");
            f.setAccessible(true);
            f.setInt(known, m.access);
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!told) System.out.println("[Antimatter] Mixin could not be told about opened methods: " + e);
            told = true;
        }
    }

    private static boolean told;

    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) { return true; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) { }
}
