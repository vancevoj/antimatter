package ee.vance.antimatter.replay;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Ledger record for one block entity instance. Render thread only. */
final class Entry {
    static final byte PROBING = 0;
    static final byte CACHED = 1;
    static final byte DYNAMIC = 2;
    static final byte REMOVED = 3;

    final BlockEntity be;
    final long pos;
    final TypeProfile profile;
    final int generation;
    Section section;
    int slot = -1;

    byte state = PROBING;
    Stream stream;
    BlockState keyState;
    int keyLight;
    long[] lightPos;
    int[] lightVal;
    long[] reads;
    boolean depsRegistered;
    /** State fingerprint after the last render we did (capture or re-check), see {@link StateProbe}. */
    long[] fpVals;
    /** Set by the client ticker hook: the fields may have moved since the last frame (phase 4). */
    boolean tickDirty;
    /** Which of the 16 sample frames checks this entry's fingerprint without a ticker run. */
    final int fpPhase;
    /** Light layers of the entry's section at its last full light check (null: always check). */
    Object keySky;
    Object keyBlock;
    boolean lightLocal;
    /** Keyable reads of the proven render (phase 3): the cache holds while all of them still give the same value. */
    Site.Read[] keyReads;
    /** Share of visits that needed a keyed re-check (moving average). */
    float keyedRate;
    /** Renderer used for the proof; instances only change on a resource reload, which drops the cache. */
    Object renderer;

    int matches;
    long firstFrame;
    long firstGameTime;
    float ptMin;
    float ptMax;
    long lastCaptureFrame = -1;
    long nextVerifyFrame;
    long retryFrame;
    int strikes;
    int dynamicCount;

    Entry(BlockEntity be, TypeProfile profile, int generation) {
        this.be = be;
        this.pos = be.getBlockPos().asLong();
        this.profile = profile;
        this.generation = generation;
        this.fpPhase = (int) (pos ^ (pos >>> 17)) & 15;
    }

    boolean inBatch() {
        Section s = section;
        return s != null && slot >= 0 && slot < s.slots.length && s.slots[slot] == this && stream != null && s.slotHash[slot] == stream.hash;
    }
}
