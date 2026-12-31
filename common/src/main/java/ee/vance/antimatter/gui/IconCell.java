package ee.vance.antimatter.gui;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** One icon: its key, where it lives in the atlas, where it was captured, and its proof state. */
final class IconCell {
    static final byte PENDING = 0;
    /** Opaque renderer (BEWLR and friends): one sample taken, waiting for a second one later in time. */
    static final byte SAMPLED = 1;
    static final byte VERIFIED = 2;
    /** Tombstone: the key draws vanilla. Holds no atlas slot. */
    static final byte REJECTED = 3;

    // key
    final long hash;
    final BakedModel model;
    final Item item;
    final int[] tints;
    /** Full stack copy for opaque renderers (their picture may depend on any component), null otherwise. */
    final ItemStack stack;
    final ModelInfo info;
    final int generation;

    // placement
    AtlasPage page;
    int slot = -1;
    /** Inner (16 x scale) square origin in page pixels, GL convention (bottom left). */
    int px;
    int py;
    /** Capture position in GUI units: slot top left and item origin z. Re-captures use exactly these. */
    float gx;
    float gy;
    float zc;

    // proof
    byte state = PENDING;
    long pixelHash;
    int busy;
    long sampledAt;
    long nextCheck;
    int checks;

    // LRU (most recent at head)
    IconCell prev;
    IconCell next;
    long lastFrame = -1;

    IconCell(long hash, BakedModel model, Item item, int[] tints, ItemStack stack, ModelInfo info, int generation) {
        this.hash = hash;
        this.model = model;
        this.item = item;
        this.tints = tints;
        this.stack = stack;
        this.info = info;
        this.generation = generation;
    }

    boolean matches(BakedModel m, Item i, int[] t, int tintCount, ItemStack s) {
        if (m != model || i != item || tintCount != tints.length) {
            return false;
        }
        for (int k = 0; k < tintCount; k++) {
            if (t[k] != tints[k]) {
                return false;
            }
        }
        if (stack != null) {
            return s.getCount() == stack.getCount() && ItemStack.isSameItemSameComponents(s, stack);
        }
        return true;
    }

    boolean opaque() {
        return stack != null;
    }
}
