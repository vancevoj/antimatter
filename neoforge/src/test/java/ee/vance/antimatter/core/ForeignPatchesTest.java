package ee.vance.antimatter.core;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Another mod's mixin, as Mixin hands its class node over: which handlers reach a method, and how. The step-aside
 * decisions of the render core, OLED, the fast model path, ambient biomes and clouds rest on this.
 */
class ForeignPatchesTest {
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String WRAP = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final String MIXIN = "foreign.mod.FooMixin";
    private static final String SOURCE = "net.minecraft.client.renderer.MultiBufferSource$BufferSource";
    private static final String TYPE = "Lnet/minecraft/client/renderer/RenderType;";
    private static final String DRAW = "(" + TYPE + "Lcom/mojang/blaze3d/vertex/BufferBuilder;)V";

    private static String observer(ClassNode node) {
        return ForeignPatches.observerExcept(node, SOURCE, "endBatch", DRAW, Set.of("getBuffer"));
    }

    @Test
    void onlyExactDrawSelectorsCanExcludeThePrivateOverload() {
        String draw = "endBatch" + DRAW;
        String owner = "L" + SOURCE.replace('.', '/') + ";";
        MethodNode first = handler("arbitrary", INJECT, List.of(draw), at("HEAD", null), true);
        MethodNode second = handler("different", INJECT, owner + draw, at("RETURN", null), false);
        second.invisibleAnnotations = second.visibleAnnotations;
        second.visibleAnnotations = null;
        // Both tag hooks coexist with the private draw overloads in the shader add-on.
        ClassNode hooks = mixin(first, second,
                handler("tag", INJECT, List.of("getBuffer"), at("HEAD", null), false),
                handler("save", INJECT, List.of("getBuffer"), at("INVOKE", null), false));
        assertNull(observer(hooks));
        assertEquals(2, ForeignPatches.hits(MIXIN, hooks, Set.of("endBatch")).size(),
                "ordinary compatibility scans must still find both handlers");
        first.desc = DRAW;
        first.visibleAnnotations.getFirst().values.set(1, List.of("endBatch(" + TYPE + ")V"));
        assertEquals("arbitrary", observer(hooks), "use the target selector, never the handler descriptor");
        assertNull(observer(mixin(handler("other", INJECT, "endLastBatch()V", at("HEAD", null), false))));
    }

    @Test
    void unknownSelectorsMixedTargetsAndDirectReplacementsBlockTheShortcut() {
        String draw = "endBatch" + DRAW;
        for (Object target : List.of("endBatch", "endBatch()V", "endBatch(" + TYPE + ")V", "endBatch(I)V",
                draw.substring(0, draw.length() - 1), "Lother/Source;" + draw, "", "*", "unknown", "/end.*/", "@Dynamic",
                List.of(), List.of(draw, "endBatch()V"), List.of(draw, "getBuffer"), List.of(draw, "*"), 12)) {
            assertNotNull(observer(mixin(handler("arbitrary", INJECT, target, at("HEAD", null), false))), target.toString());
        }
        MethodNode hook = handler("hook", INJECT, draw, at("RETURN", null), false);
        hook.invisibleAnnotations = handler("unused", WRAP, "endBatch", at("INVOKE", null), false).visibleAnnotations;
        assertNotNull(observer(mixin(hook)), "inspect all annotations");
        hook.invisibleAnnotations = null;
        hook.visibleAnnotations.getFirst().values.addAll(List.of("target", List.of("unknown")));
        assertNotNull(observer(mixin(hook)), "alternate selectors");
        hook.visibleAnnotations.getFirst().values.clear();
        assertNotNull(observer(mixin(hook)), "missing selector");
        assertNotNull(observer(null));
        MethodNode replacement = new MethodNode(Opcodes.ACC_PRIVATE, "endBatch", DRAW, null, null);
        assertNotNull(observer(mixin(replacement)));
        replacement.visibleAnnotations = List.of(new AnnotationNode("Lorg/spongepowered/asm/mixin/Overwrite;"));
        assertNotNull(observer(mixin(replacement)));
    }

    private static AnnotationNode at(String value, String target) {
        AnnotationNode a = new AnnotationNode(AT);
        a.values = new ArrayList<>(List.of("value", value));
        if (target != null) {
            a.values.addAll(List.of("target", target));
        }
        return a;
    }

    private static MethodNode handler(String name, String annotation, Object method, AnnotationNode at, Boolean cancellable) {
        MethodNode m = new MethodNode(Opcodes.ACC_PRIVATE, name, "()V", null, null);
        AnnotationNode a = new AnnotationNode(annotation);
        a.values = new ArrayList<>(List.of("method", method));
        if (at != null) {
            a.values.addAll(List.of("at", List.of(at)));
        }
        if (cancellable != null) {
            a.values.addAll(List.of("cancellable", cancellable));
        }
        m.visibleAnnotations = new ArrayList<>(List.of(a));
        return m;
    }

    private static ClassNode mixin(MethodNode... methods) {
        ClassNode cn = new ClassNode();
        cn.name = MIXIN.replace('.', '/');
        cn.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT;
        cn.methods.addAll(List.of(methods));
        return cn;
    }

    @Test
    void cancellableHeadInjectionIsFoundAndReplacesTheBody() {
        ClassNode cn = mixin(handler("veil$apply", INJECT, List.of("apply"), at("HEAD", null), true));
        List<ForeignPatches.Hit> hits = ForeignPatches.hits(MIXIN, cn, Set.of("apply"));
        assertEquals(1, hits.size());
        ForeignPatches.Hit h = hits.get(0);
        assertEquals("veil$apply", h.handler());
        assertEquals("Inject", h.kind());
        assertEquals("HEAD", h.at());
        assertTrue(h.cancellable());
        assertTrue(h.replacesBody());
        assertTrue(ForeignPatches.hits(MIXIN, cn, Set.of("clear")).isEmpty(), "another method is not reached");
    }

    @Test
    void wrappedCallKeepsItsTargetAndDoesNotReplaceTheBody() {
        String getBiome = "Lnet/minecraft/client/multiplayer/ClientLevel;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;";
        ClassNode cn = mixin(handler("wrapBiome", WRAP, List.of("doAnimateTick"), at("INVOKE", getBiome), null));
        ForeignPatches.Hit h = ForeignPatches.hits(MIXIN, cn, Set.of("doAnimateTick")).get(0);
        assertEquals("WrapOperation", h.kind());
        assertEquals(getBiome, h.target());
        assertFalse(h.replacesBody());
    }

    @Test
    void selectorsWithDescriptorOwnerWildcardOrRegexCount() {
        assertEquals(1, ForeignPatches.hits(MIXIN, mixin(handler("a", INJECT, List.of("render(Lcom/mojang/blaze3d/vertex/PoseStack;)V"),
                at("TAIL", null), null)), Set.of("render")).size());
        assertEquals(1, ForeignPatches.hits(MIXIN, mixin(handler("b", INJECT, List.of("Lnet/minecraft/Foo;render(I)V"),
                at("TAIL", null), null)), Set.of("render")).size());
        assertEquals(1, ForeignPatches.hits(MIXIN, mixin(handler("c", INJECT, List.of("*"), at("HEAD", null), null)), Set.of("render")).size());
        assertEquals(1, ForeignPatches.hits(MIXIN, mixin(handler("d", INJECT, List.of("/rend.*/"), at("HEAD", null), null)), Set.of("render")).size());
        assertTrue(ForeignPatches.hits(MIXIN, mixin(handler("e", INJECT, List.of("renderSky"), at("HEAD", null), null)), Set.of("render")).isEmpty(),
                "a longer name is another method");
    }

    @Test
    void constructorSelectorsReachOnlyConstructors() {
        // AsyncParticles injects at RETURN of "<init>*" on LevelChunk: no named method of the chunk is reached
        for (String sel : new String[]{"<init>*", "<init>", "<init>(Lnet/minecraft/world/level/Level;)V", "<clinit>"}) {
            assertTrue(ForeignPatches.hits(MIXIN, mixin(handler("onInit", INJECT, List.of(sel), at("RETURN", null), null)),
                    Set.of("getFluidState", "getNoiseBiome")).isEmpty(), sel);
        }
        assertEquals(1, ForeignPatches.hits(MIXIN, mixin(handler("onInit", INJECT, List.of("<init>*"), at("RETURN", null), null)),
                Set.of("<init>")).size());
        assertEquals(1, ForeignPatches.hits(MIXIN, mixin(handler("onInit", INJECT, List.of("<init>*"), at("RETURN", null), null)),
                Set.of()).size(), "any behaviour-changing mixin still counts for a whole class");
    }

    @Test
    void overwriteAndMergedMethodCountShadowDoesNot() {
        MethodNode over = new MethodNode(Opcodes.ACC_PUBLIC, "tick", "()V", null, null);
        over.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode("Lorg/spongepowered/asm/mixin/Overwrite;")));
        assertEquals("Overwrite", ForeignPatches.hits(MIXIN, mixin(over), Set.of("tick")).get(0).kind());
        assertTrue(ForeignPatches.hits(MIXIN, mixin(over), Set.of("tick")).get(0).replacesBody());
        MethodNode shadow = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "tick", "()V", null, null);
        shadow.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode("Lorg/spongepowered/asm/mixin/Shadow;")));
        assertTrue(ForeignPatches.hits(MIXIN, mixin(shadow), Set.of("tick")).isEmpty());
    }

    @Test
    void accessorInterfacesChangeNothingAndUnreadableMixinsCount() {
        ClassNode acc = new ClassNode();
        acc.name = "foreign/mod/FooAccessor";
        acc.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT;
        MethodNode get = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getX", "()I", null, null);
        get.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode("Lorg/spongepowered/asm/mixin/gen/Accessor;")));
        acc.methods.add(get);
        assertTrue(ForeignPatches.hits("foreign.mod.FooAccessor", acc, Set.of()).isEmpty());
        assertTrue(ForeignPatches.hits("foreign.mod.FooAccessor", acc, Set.of("getX")).isEmpty());
        List<ForeignPatches.Hit> unreadable = ForeignPatches.hits(MIXIN, null, Set.of("apply"));
        assertEquals(1, unreadable.size());
        assertTrue(unreadable.get(0).replacesBody());
        assertEquals(1, ForeignPatches.hits(MIXIN, mixin(handler("x", INJECT, List.of("foo"), at("HEAD", null), null)), Set.of()).size(),
                "any behaviour-changing mixin counts for a whole class");
    }

    @Test
    void onlyPlainBoundaryInjectionsAreOutsideLoops() {
        var head = handler("start", INJECT, "compileSections", at("HEAD", null), true);
        var tail = handler("end", INJECT, "compileSections", at("TAIL", null), false);
        var shifted = handler("shift", INJECT, "compileSections", at("RETURN", null), false);
        var sliced = handler("slice", INJECT, "compileSections", at("HEAD", null), false);
        var mixed = handler("mixed", INJECT, "compileSections", at("HEAD", null), false);
        var wrapped = handler("wrap", WRAP, "compileSections", at("HEAD", null), false);
        var pos = at("RETURN", null);
        pos.values.addAll(List.of("shift", "BEFORE"));
        shifted.visibleAnnotations.getFirst().values.set(3, List.of(pos));
        sliced.visibleAnnotations.getFirst().values.addAll(List.of("slice", List.of("part")));
        mixed.visibleAnnotations.getFirst().values.set(3, List.of(at("HEAD", null), at("INVOKE", "isDirty")));
        var hits = ForeignPatches.hits(MIXIN, mixin(head, tail, shifted, sliced, mixed, wrapped), Set.of("compileSections"));
        assertEquals(List.of(true, true, false, false, false, false), hits.stream().map(ForeignPatches.Hit::boundaryOnly).toList());
    }
}
