package ee.vance.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;

import java.util.function.BooleanSupplier;

/**
 * May a section be built for the first time? The game asks for all eight chunks around it, for every waiting section in
 * every frame, and a view that is still filling has hundreds waiting. The answer is the same for a whole column and
 * stays until a chunk comes, goes or gets its light.
 */
public final class Ready {
    private static final Long2ByteOpenHashMap KNOWN = new Long2ByteOpenHashMap();
    private static ClientLevel level;
    private static boolean changed;

    private Ready() {
    }

    /** The world is left. */
    public static void forget() {
        level = null;
        KNOWN.clear();
    }

    /** Chunks or their light changed. Only the client's own, on the game thread. */
    public static void change() {
        if (RenderSystem.isOnRenderThread()) changed = true;
    }

    public static boolean column(ClientLevel l, long node, BooleanSupplier game) {
        if (changed || l != level) {
            KNOWN.clear();
            level = l;
            changed = false;
        }
        long column = SectionPos.getZeroNode(node);
        byte k = KNOWN.get(column);
        if (k == 0) {
            KNOWN.put(column, k = (byte) (game.getAsBoolean() ? 1 : 2));
        }
        return k == 1;
    }
}
