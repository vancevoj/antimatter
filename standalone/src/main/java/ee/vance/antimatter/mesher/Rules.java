package ee.vance.antimatter.mesher;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.BlockPos;
import net.minecraft.world.IBlockAccess;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;

/** Which blocks have rules of their own, found out from their classes: a block that keeps the common rule can be answered without asking it. */
final class Rules {
    private static final ConcurrentHashMap<String, Boolean> KNOWN = new ConcurrentHashMap<String, Boolean>();
    // 1.8.9 also has isBlockSolid and colorMultiplier with the same shapes.
    private static final Method SIDE = find("shouldSideBeRendered", "func_176225_a", "a", IBlockAccess.class, BlockPos.class, EnumFacing.class);
    private static final Method LIGHT = find("getMixedBrightnessForBlock", "func_176207_c", "c", IBlockAccess.class, BlockPos.class);
    private static final Method ACTUAL = find("getActualState", "func_176221_a", "a", IBlockState.class, IBlockAccess.class, BlockPos.class);

    private Rules() {
    }

    private static Method find(String named, String srg, String obf, Class<?>... args) {
        for (String name : new String[]{named, srg, obf}) {
            try { return Block.class.getDeclaredMethod(name, args); }
            catch (NoSuchMethodException missing) { }
        }
        return null;
    }

    static boolean own(Block b, String what) {
        String key = b.getClass().getName() + what;
        Boolean o = KNOWN.get(key);
        if (o == null) KNOWN.put(key, o = look(b.getClass(), what.equals("side") ? SIDE : what.equals("light") ? LIGHT : ACTUAL));
        return o;
    }

    private static boolean look(Class<?> c, Method m) {
        if (m == null) return true;
        try {
            for (; c != Block.class; c = c.getSuperclass()) for (Method x : c.getDeclaredMethods()) if (x.getName().equals(m.getName()) && java.util.Arrays.equals(x.getParameterTypes(), m.getParameterTypes())) return true;
            return false;
        } catch (LinkageError unknown) {
            return true;
        }
    }
}
