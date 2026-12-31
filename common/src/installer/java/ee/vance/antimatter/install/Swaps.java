package ee.vance.antimatter.install;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.util.*;

/**
 * Calls of the game that make a new copy of the same short list every time (the values of an enum) get one list that stays. The game only
 * reads these lists. One rule per line: class, class of ours, method of ours.
 */
public final class Swaps {
    private final Set<String> client = new HashSet<String>();
    private final Map<String, String[]> rules = new HashMap<String, String[]>();
    public int changed;

    public Swaps(List<String> lines) {
        for (String l : lines) if (!l.isEmpty()) {
            String[] p = l.split(" ");
            if (p[0].equals("client")) client.add(p[1]);
            else rules.put(p[0], p);
        }
    }

    /** The changed class, or null. */
    public byte[] apply(String name, byte[] in) {
        if (!client.contains(name)) return null;
        ClassReader r = new ClassReader(in);
        if (Collections.disjoint(rules.keySet(), references(in))) return null;
        ClassNode c = new ClassNode();
        r.accept(c, 0);
        boolean did = false;
        for (MethodNode m : c.methods) for (AbstractInsnNode i = m.instructions.getFirst(); i != null; i = i.getNext()) {
            if (i.getOpcode() != Opcodes.INVOKESTATIC) continue;
            MethodInsnNode x = (MethodInsnNode) i;
            String[] p = rules.get(x.owner);
            if (p == null || !x.name.equals("values") || !x.desc.startsWith("()[")) continue;
            x.owner = p[1];
            x.name = p[2];
            did = true;
            changed++;
        }
        if (!did) return null;
        ClassWriter w = new ClassWriter(0);
        c.accept(w);
        return w.toByteArray();
    }

    /** Names of every class a class file refers to, from its constant pool. */
    static Set<String> references(byte[] b) {
        ClassReader r = new ClassReader(b);
        Set<String> out = new HashSet<String>();
        char[] buf = new char[r.getMaxStringLength()];
        for (int i = 1; i < r.getItemCount(); i++) {
            int at = r.getItem(i);
            if (at > 0 && r.readByte(at - 1) == 7) {
                String n = r.readUTF8(at, buf);
                if (n != null && !n.startsWith("[")) out.add(n);
            }
        }
        return out;
    }
}
