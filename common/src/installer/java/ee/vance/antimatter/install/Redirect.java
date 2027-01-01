package ee.vance.antimatter.install;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.util.*;

/**
 * Sends the OpenGL calls of a class to Antimatter's own class of the same method names (gl/GL) instead of LWJGL. What that class does not
 * have stays as it is; calls it should know about but does not are led in by GL.sync(), so nothing is drawn with settings that still wait.
 */
public final class Redirect {
    private static final String OURS = "ee/vance/antimatter/gl/GL";
    /** Beginnings of the calls that neither draw nor depend on a setting. */
    private static final String[] HARMLESS = {"glGen", "glGetString", "glGetError", "glIs", "glShaderSource", "glCompileShader", "glCreate", "glAttach", "glLinkProgram", "glGetAttribLocation", "glGetUniformLocation", "glGetProgram", "glGetShader", "glGetInfoLog", "glGetObjectParameter",
            "glUniform", "glDeleteShader", "glDeleteProgram", "glDeleteObject", "glDeleteBuffers", "glDeleteLists", "glDeleteFramebuffers", "glDeleteRenderbuffers", "glDeleteQueries", "glPixelStore", "glBufferData", "glBufferSubData", "glBindRenderbuffer", "glRenderbufferStorage",
            "glFramebufferRenderbuffer", "glCheckFramebufferStatus", "glColorPointer", "glTexCoordPointer", "glNormalPointer", "glHint", "glFinish", "glFlush", "glDebug", "glObjectLabel"};

    private final Set<String> known = new HashSet<String>();
    /** Calls that got a GL.sync() in front, for the build to show. */
    public final Set<String> strangers = new TreeSet<String>();
    public int changed;

    /** ours: the class file of gl/GL. */
    public Redirect(byte[] ours) {
        new ClassReader(ours).accept(new ClassVisitor(Opcodes.ASM5) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if ((access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) == (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC) && (name.startsWith("gl") || name.equals("update"))) known.add(name + desc);
                return null;
            }
        }, ClassReader.SKIP_CODE);
    }

    /** The changed class, or null when it has no such calls. */
    public byte[] apply(byte[] in) {
        ClassReader r = new ClassReader(in);
        boolean any = false;
        char[] buf = new char[r.getMaxStringLength()];
        for (int i = 1; i < r.getItemCount() && !any; i++) {
            int at = r.getItem(i);
            if (at > 0 && r.readByte(at - 1) == 7) {
                String n = r.readUTF8(at, buf);
                any = n != null && n.startsWith("org/lwjgl/") && gl(n);
            }
        }
        if (!any) return null;
        ClassNode c = new ClassNode();
        r.accept(c, 0);
        boolean did = false;
        for (MethodNode m : c.methods) for (AbstractInsnNode i = m.instructions.getFirst(); i != null; i = i.getNext()) {
            if (i.getOpcode() != Opcodes.INVOKESTATIC) continue;
            MethodInsnNode x = (MethodInsnNode) i;
            if (!gl(x.owner)) continue;
            if (x.owner.endsWith("/Display") ? x.name.equals("update") && x.desc.equals("()V") : known.contains(x.name + x.desc)) {
                x.owner = OURS;
                did = true;
                changed++;
            } else if (x.name.startsWith("gl") && !harmless(x.name)) {
                strangers.add(x.owner.substring(17) + "." + x.name + x.desc);
                m.instructions.insertBefore(x, new MethodInsnNode(Opcodes.INVOKESTATIC, OURS, "sync", "()V", false));
                did = true;
            }
        }
        if (!did) return null;
        ClassWriter w = new ClassWriter(0);
        c.accept(w);
        return w.toByteArray();
    }

    private static boolean gl(String owner) {
        return owner.startsWith("org/lwjgl/opengl/") && !owner.equals("org/lwjgl/opengl/GLContext") || owner.equals("org/lwjgl/util/glu/Project");
    }

    private static boolean harmless(String name) {
        for (String h : HARMLESS) if (name.startsWith(h)) return true;
        return false;
    }
}
