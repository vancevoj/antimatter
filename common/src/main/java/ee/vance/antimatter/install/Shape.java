package ee.vance.antimatter.install;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Gives a few classes of 1.20.1 the outline of the version the shared source is written for, before any patch is
 * applied. Nothing the game does changes; the pieces only sit where the patches look for them.
 */
final class Shape implements Opcodes {
    private static final String LR = "net/minecraft/client/renderer/LevelRenderer", GRAPH = "net/minecraft/client/renderer/SectionOcclusionGraph",
            NODE = GRAPH + "$Node", DISPATCHER = "net/minecraft/client/renderer/chunk/SectionRenderDispatcher", SECTION = DISPATCHER + "$RenderSection",
            COMPILED = DISPATCHER + "$CompiledSection", REBUILD = SECTION + "$RebuildTask", LIST = "it/unimi/dsi/fastutil/objects/ObjectArrayList",
            SORTING = "com/mojang/blaze3d/vertex/VertexSorting", VEC3 = "net/minecraft/world/phys/Vec3",
            SHADER = "net/minecraft/client/renderer/ShaderInstance", BUFFER = "com/mojang/blaze3d/vertex/VertexBuffer", MODE = "com/mojang/blaze3d/vertex/VertexFormat$Mode",
            MATRIX = "org/joml/Matrix4f", WINDOW = "com/mojang/blaze3d/platform/Window", MC = "net/minecraft/client/Minecraft", SYSTEM = "com/mojang/blaze3d/systems/RenderSystem",
            UNIFORMS = "(L" + MODE + ";L" + MATRIX + ";L" + MATRIX + ";L" + WINDOW + ";)V";

    static final Set<String> CLASSES = Set.of(LR, SECTION, COMPILED, REBUILD, SHADER, BUFFER);

    private Shape() {
    }

    static void change(ClassNode c) {
        switch (c.name) {
            case LR -> renderer(c);
            case SECTION -> section(c);
            case COMPILED -> c.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC, "EMPTY", "L" + COMPILED + ";", null, null));
            case REBUILD -> rebuild(c);
            case SHADER -> shader(c);
            case BUFFER -> buffer(c);
            default -> throw new IllegalStateException(c.name);
        }
    }

    private static MethodNode method(ClassNode c, String name) {
        List<MethodNode> l = c.methods.stream().filter(m -> m.name.equals(name)).toList();
        if (l.size() != 1) throw new IllegalStateException(l.size() + " methods " + c.name + "." + name);
        return l.get(0);
    }

    private static AbstractInsnNode only(MethodNode m, Predicate<AbstractInsnNode> p, String what) {
        AbstractInsnNode hit = null;
        for (AbstractInsnNode n : m.instructions) {
            if (!p.test(n)) continue;
            if (hit != null) throw new IllegalStateException("more than one " + what + " in " + m.name);
            hit = n;
        }
        if (hit == null) throw new IllegalStateException("no " + what + " in " + m.name);
        return hit;
    }

    private static boolean call(AbstractInsnNode n, String owner, String name) { return n instanceof MethodInsnNode m && m.owner.equals(owner) && m.name.equals(name); }
    private static boolean field(AbstractInsnNode n, String owner, String name) { return n instanceof FieldInsnNode f && f.owner.equals(owner) && f.name.equals(name); }

    /** The list of visible sections holds the sections themselves, and the graph is an object of its own. */
    private static void renderer(ClassNode c) {
        for (String name : List.of("countRenderedSections", "renderLevel", "renderSectionLayer", "compileSections", "renderDebug")) {
            MethodNode m = method(c, name);
            boolean debug = name.equals("renderDebug");
            int casts = 0;
            for (AbstractInsnNode n : m.instructions.toArray()) {
                if (n instanceof TypeInsnNode t && t.getOpcode() == CHECKCAST && t.desc.equals(NODE)) {
                    casts++;
                    t.desc = SECTION;
                    if (debug) {
                        InsnList l = new InsnList();
                        l.add(new VarInsnNode(ALOAD, 0));
                        l.add(new FieldInsnNode(GETFIELD, LR, "sectionOcclusionGraph", "L" + GRAPH + ";"));
                        l.add(new InsnNode(SWAP));
                        l.add(new MethodInsnNode(INVOKEVIRTUAL, GRAPH, "getNode", "(L" + SECTION + ";)L" + NODE + ";"));
                        m.instructions.insert(t, l);
                        m.maxStack += 1;
                    }
                }
                if (debug) continue;
                if (field(n, NODE, "section")) m.instructions.remove(n);
                else if (call(n, NODE, "isAxisAlignedWith")) ((MethodInsnNode) n).owner = SECTION;
                else if (n instanceof MethodInsnNode x && x.owner.equals(NODE)) throw new IllegalStateException(name + " uses " + x.name);
                else if (n instanceof FrameNode f) {
                    if (f.local != null) f.local.replaceAll(o -> NODE.equals(o) ? SECTION : o);
                    if (f.stack != null) f.stack.replaceAll(o -> NODE.equals(o) ? SECTION : o);
                }
            }
            if (casts == 0) throw new IllegalStateException("no section loop in " + name);
            if (!debug && m.localVariables != null) for (LocalVariableNode v : m.localVariables) if (v.desc.equals("L" + NODE + ";")) v.desc = "L" + SECTION + ";";
        }
        c.fields.add(new FieldNode(ACC_PRIVATE | ACC_FINAL, "sectionOcclusionGraph", "L" + GRAPH + ";", null, null));
        MethodNode init = method(c, "<init>");
        AbstractInsnNode storage = only(init, n -> n.getOpcode() == PUTFIELD && field(n, LR, "renderChunkStorage"), "graph storage");
        InsnList make = new InsnList();
        make.add(new VarInsnNode(ALOAD, 0));
        make.add(new TypeInsnNode(NEW, GRAPH));
        make.add(new InsnNode(DUP));
        make.add(new VarInsnNode(ALOAD, 0));
        make.add(new FieldInsnNode(GETFIELD, LR, "renderChunkStorage", "Ljava/util/concurrent/atomic/AtomicReference;"));
        make.add(new MethodInsnNode(INVOKESPECIAL, GRAPH, "<init>", "(Ljava/util/concurrent/atomic/AtomicReference;)V"));
        make.add(new FieldInsnNode(PUTFIELD, LR, "sectionOcclusionGraph", "L" + GRAPH + ";"));
        init.instructions.insert(storage, make);
        init.maxStack = Math.max(init.maxStack, 4);
        layerUniforms(c);
        // applyFrustum: clear the list, let the graph fill it.
        MethodNode apply = method(c, "applyFrustum");
        AbstractInsnNode clear = only(apply, n -> call(n, LIST, "clear"), "clear"), end = apply.instructions.getLast();
        while (!(end instanceof MethodInsnNode e && e.name.equals("getProfiler"))) end = end.getPrevious();
        end = end.getPrevious().getPrevious(); // this, minecraft
        for (AbstractInsnNode n = clear.getNext(); n != end; ) {
            AbstractInsnNode next = n.getNext();
            apply.instructions.remove(n);
            n = next;
        }
        for (AbstractInsnNode n = end; n != null; ) {
            AbstractInsnNode next = n.getNext();
            if (n instanceof FrameNode) apply.instructions.remove(n);
            n = next;
        }
        InsnList fill = new InsnList();
        fill.add(new VarInsnNode(ALOAD, 0));
        fill.add(new FieldInsnNode(GETFIELD, LR, "sectionOcclusionGraph", "L" + GRAPH + ";"));
        fill.add(new VarInsnNode(ALOAD, 1));
        fill.add(new VarInsnNode(ALOAD, 0));
        fill.add(new FieldInsnNode(GETFIELD, LR, "visibleSections", "L" + LIST + ";"));
        fill.add(new MethodInsnNode(INVOKEVIRTUAL, GRAPH, "addSectionsInFrustum", "(Lnet/minecraft/client/renderer/culling/Frustum;Ljava/util/List;)V"));
        apply.instructions.insert(clear, fill);
        apply.localVariables = null;
        apply.maxStack = Math.max(apply.maxStack, 3);
    }

    /** What every draw sets before a shader is used is one method of the shader. */
    private static void shader(ClassNode c) {
        MethodNode m = new MethodNode(ACC_PUBLIC, "setDefaultUniforms", UNIFORMS, null, null);
        for (int i = 0; i < 5; i++) m.visitVarInsn(ALOAD, i);
        m.visitMethodInsn(INVOKESTATIC, "ee/vance/antimatter/plain/OldGame", "uniforms", "(L" + SHADER + ";" + UNIFORMS.substring(1), false);
        m.visitInsn(RETURN);
        m.visitMaxs(5, 5);
        c.methods.add(m);
    }

    /** From the first instruction up to and with the lights, the last of them. */
    private static void instead(MethodNode m, AbstractInsnNode first, InsnList call) {
        AbstractInsnNode last = only(m, n -> call(n, SYSTEM, "setupShaderLights"), "shader lights"), after = last.getNext();
        for (AbstractInsnNode n = first; n != after; ) {
            AbstractInsnNode next = n.getNext();
            if (!(n instanceof LabelNode)) m.instructions.remove(n);
            n = next;
        }
        m.instructions.insertBefore(after, call);
    }

    private static void buffer(ClassNode c) {
        MethodNode m = method(c, "_drawWithShader");
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, 3));
        l.add(new VarInsnNode(ALOAD, 0));
        l.add(new FieldInsnNode(GETFIELD, BUFFER, "mode", "L" + MODE + ";"));
        l.add(new VarInsnNode(ALOAD, 1));
        l.add(new VarInsnNode(ALOAD, 2));
        l.add(new MethodInsnNode(INVOKESTATIC, MC, "getInstance", "()L" + MC + ";"));
        l.add(new MethodInsnNode(INVOKEVIRTUAL, MC, "getWindow", "()L" + WINDOW + ";"));
        l.add(new MethodInsnNode(INVOKEVIRTUAL, SHADER, "setDefaultUniforms", UNIFORMS));
        instead(m, m.instructions.getFirst(), l);
        for (AbstractInsnNode n : m.instructions.toArray()) if (n instanceof FrameNode) m.instructions.remove(n); // no branches are left
        m.localVariables = null;
        m.maxStack = Math.max(m.maxStack, 5);
    }

    private static void layerUniforms(ClassNode c) {
        MethodNode m = method(c, "renderSectionLayer");
        AbstractInsnNode shader = only(m, n -> call(n, SYSTEM, "getShader"), "shader").getNext();
        int slot = ((VarInsnNode) shader).var;
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, slot));
        l.add(new FieldInsnNode(GETSTATIC, MODE, "QUADS", "L" + MODE + ";"));
        l.add(new VarInsnNode(ALOAD, 2));
        l.add(new MethodInsnNode(INVOKEVIRTUAL, "com/mojang/blaze3d/vertex/PoseStack", "last", "()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"));
        l.add(new MethodInsnNode(INVOKEVIRTUAL, "com/mojang/blaze3d/vertex/PoseStack$Pose", "pose", "()L" + MATRIX + ";"));
        l.add(new VarInsnNode(ALOAD, 9));
        l.add(new VarInsnNode(ALOAD, 0));
        l.add(new FieldInsnNode(GETFIELD, LR, "minecraft", "L" + MC + ";"));
        l.add(new MethodInsnNode(INVOKEVIRTUAL, MC, "getWindow", "()L" + WINDOW + ";"));
        l.add(new MethodInsnNode(INVOKEVIRTUAL, SHADER, "setDefaultUniforms", UNIFORMS));
        instead(m, shader.getNext(), l);
        m.maxStack = Math.max(m.maxStack, 6);
    }

    /** setCompiled and createVertexSorting: what 1.20.1 writes out where it needs it. */
    private static void section(ClassNode c) {
        MethodNode m = new MethodNode(0, "setCompiled", "(L" + COMPILED + ";)V", null, null);
        m.visitVarInsn(ALOAD, 0);
        m.visitFieldInsn(GETFIELD, SECTION, "compiled", "Ljava/util/concurrent/atomic/AtomicReference;");
        m.visitVarInsn(ALOAD, 1);
        m.visitMethodInsn(INVOKEVIRTUAL, "java/util/concurrent/atomic/AtomicReference", "set", "(Ljava/lang/Object;)V", false);
        m.visitVarInsn(ALOAD, 0);
        m.visitFieldInsn(GETFIELD, SECTION, "initialCompilationCancelCount", "Ljava/util/concurrent/atomic/AtomicInteger;");
        m.visitInsn(ICONST_0);
        m.visitMethodInsn(INVOKEVIRTUAL, "java/util/concurrent/atomic/AtomicInteger", "set", "(I)V", false);
        m.visitVarInsn(ALOAD, 0);
        m.visitFieldInsn(GETFIELD, SECTION, outer(c), "L" + DISPATCHER + ";");
        m.visitFieldInsn(GETFIELD, DISPATCHER, "renderer", "L" + LR + ";");
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKEVIRTUAL, LR, "addRecentlyCompiledSection", "(L" + SECTION + ";)V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(2, 2);
        c.methods.add(m);
        MethodNode s = new MethodNode(0, "createVertexSorting", "()L" + SORTING + ";", null, null);
        s.visitVarInsn(ALOAD, 0);
        s.visitFieldInsn(GETFIELD, SECTION, outer(c), "L" + DISPATCHER + ";");
        s.visitMethodInsn(INVOKEVIRTUAL, DISPATCHER, "getCameraPosition", "()L" + VEC3 + ";", false);
        s.visitVarInsn(ALOAD, 0);
        s.visitFieldInsn(GETFIELD, SECTION, "origin", "Lnet/minecraft/core/BlockPos$MutableBlockPos;");
        s.visitMethodInsn(INVOKESTATIC, "ee/vance/antimatter/plain/OldGame", "sortingFrom", "(L" + VEC3 + ";Lnet/minecraft/core/BlockPos;)L" + SORTING + ";", false);
        s.visitInsn(ARETURN);
        s.visitMaxs(2, 1);
        c.methods.add(s);
    }

    private static String outer(ClassNode c) {
        return c.fields.stream().filter(f -> (f.access & ACC_SYNTHETIC) != 0 && f.desc.equals("L" + DISPATCHER + ";")).findFirst().orElseThrow().name;
    }

    /** The finished section is published by setCompiled. */
    private static void rebuild(ClassNode c) {
        MethodNode m = null;
        for (MethodNode x : c.methods) for (AbstractInsnNode n : x.instructions) if (call(n, LR, "addRecentlyCompiledSection")) m = x;
        if (m == null) throw new IllegalStateException("no publishing in " + c.name);
        AbstractInsnNode first = only(m, n -> field(n, SECTION, "compiled"), "compiled"), last = only(m, n -> call(n, LR, "addRecentlyCompiledSection"), "publishing");
        AbstractInsnNode mesh = first.getNext();
        if (!(mesh instanceof VarInsnNode v && v.getOpcode() == ALOAD)) throw new IllegalStateException("another way of publishing");
        int slot = ((VarInsnNode) mesh).var;
        // The section is on the stack already.
        for (AbstractInsnNode n = first; ; ) {
            AbstractInsnNode next = n.getNext();
            m.instructions.remove(n);
            if (n == last) {
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, slot));
                l.add(new MethodInsnNode(INVOKEVIRTUAL, SECTION, "setCompiled", "(L" + COMPILED + ";)V"));
                m.instructions.insertBefore(next, l);
                return;
            }
            n = next;
        }
    }
}
