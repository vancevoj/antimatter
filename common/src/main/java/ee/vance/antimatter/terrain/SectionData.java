package ee.vance.antimatter.terrain;

/**
 * Where one render section's meshes live in the region store (render thread only). One slot per chunk layer.
 * Vertex offsets are in vertices of the store's stride, index offsets in elements of the page's index arena.
 */
public final class SectionData {
    Region region;
    /** Position inside the region, 0 to 255: x | z << 3 | y << 6 (written into every vertex). */
    int slot;
    final int[] vStart = new int[Terrain.LAYERS];
    /** Page holding each layer's vertices (and own indices), null = no mesh. */
    final Pages.Page[] page = new Pages.Page[Terrain.LAYERS];
    /** Vertices allocated; 0 = no mesh in this layer. */
    final int[] vCount = new int[Terrain.LAYERS];
    /** The layer's mesh is only layer-move copies of a shader pack (no area with vanilla's shaders). */
    final boolean[] copiesOnly = new boolean[Terrain.LAYERS];
    /** Indices to draw (vanilla's indexCount of the last mesh upload). */
    final int[] iCount = new int[Terrain.LAYERS];
    /** Own index range (translucent: sorted indices), -1 = shared sequential quad indices. */
    final int[] iStart = new int[Terrain.LAYERS];
    final int[] iCap = new int[Terrain.LAYERS];
    /**
     * Indices the last index upload held (the mesh's own, or a resort's). Vanilla's {@code uploadIndexBuffer} replaces
     * the whole index buffer: a resort computed for an older mesh with fewer quads leaves only that many indices
     * (vanilla draws its index count from the mesh and reads nothing past the buffer), so the store draws
     * {@code min(iCount, iValid)}.
     */
    final int[] iValid = new int[Terrain.LAYERS];
    /** Index type of the last mesh (resorted index buffers come in the same type). */
    final int[] iBytes = new int[Terrain.LAYERS];
    /** Copy of the last sorted index bytes per layer (a resort that produced the same order skips its upload). */
    final byte[][] lastIndices = new byte[Terrain.LAYERS][];
    /** Translucent order on the GPU with the camera it was sorted for and its exact radius, null = unknown. */
    SortMemo sorted;
    /** The host terrain vertex this section was last sent back to the builders for (missing pack stream data), or null. */
    Object sideFor;
    /** Per layer, the pack's data the mesh in the store was recorded with ({@code ShaderBridge.TerrainVertex}), null: none or not all of it. */
    final Object[] sideData = new Object[Terrain.LAYERS];
    /** Upload sequence number of each layer's mesh (stale check after a recompile without that layer). */
    final long[] seq = new long[Terrain.LAYERS];
    /** Facing bin of every quad in vanilla's order (terrain.faceSkip), null = none. */
    final byte[][] qbins = new byte[Terrain.LAYERS][];
    /**
     * terrain.faceSkip per layer: the bins (bit per bin) the index list at {@code skipStart} holds (-1 = no list), its
     * index count and capacity in the page's index arena, and the bins the current draw command uses (0 = the full
     * mesh through the page's sequential prefix).
     */
    final int[] skipMask = new int[Terrain.LAYERS];
    final int[] skipStart = new int[Terrain.LAYERS];
    final int[] skipCount = new int[Terrain.LAYERS];
    final int[] skipCap = new int[Terrain.LAYERS];
    final int[] drawMask = new int[Terrain.LAYERS];
    /** Face pass stamp this section's skip decisions were made against (0 = not yet). */
    int faceEval;
    /**
     * terrain.faceSkip, kept decisions: the last face pass evaluation of this section left every layer settled (a second
     * evaluation with the same bins would change nothing), at the eye {@link #okEx}..., with the extreme finite planes
     * per axis of the layers whose bins it looked at ({@link #okB}: per direction, low above high = none);
     * cleared by any change the occlusion build hears of. Valid for {@link #faceOkEpoch}.
     */
    boolean faceOk;
    int faceOkEpoch;
    /** The layer mask the kept decisions were made with. */
    int okMask;
    double okEx;
    double okEy;
    double okEz;
    final float[] okB = new float[FaceBins.BOUNDS];
    /** Bins with quads per layer (bit per bin, bin 0 included). */
    final int[] binsPresent = new int[Terrain.LAYERS];
    /** Extreme plane per facing bin of each layer (see MeshPrep.quadBins). */
    final float[][] planes = new float[Terrain.LAYERS][];
    /** Exact bounds of each layer's geometry relative to the section origin (min xyz, max xyz), null = unknown. */
    final float[][] bounds = new float[Terrain.LAYERS][];
    /** ScreenRect's cache per layer: the rectangle, and the view, bounds array and origin it was made for. */
    final float[][] rect = new float[Terrain.LAYERS][];
    final int[] rectView = new int[Terrain.LAYERS];
    final float[][] rectBounds = new float[Terrain.LAYERS][];
    final long[] rectOrigin = new long[Terrain.LAYERS];
    final boolean[] rectNull = new boolean[Terrain.LAYERS];

    // occlusion (render thread)
    /** Queued for the occlusion build's dirty list (Occlusion.sectionChanged). */
    boolean occDirty;
    long frameMark;
    int frameIdx;
    /** Visible at the last test that was read back (phase 1 next time). New sections start hidden, so they are tested. */
    boolean visibleHint;
    long hintFrame;
    // GL 3.3 query occlusion
    boolean qCandidate;
    long qMark;

    private float[] union;
    private boolean unionDirty = true;

    /** A layer's mesh or bounds changed: the union is computed again on next use. */
    void boundsChanged() {
        unionDirty = true;
    }

    /**
     * Union of the layer bounds, null when any layer with geometry has none (such a section is always drawn). Cached
     * until a layer changes; callers only read it.
     */
    float[] unionBounds() {
        if (!unionDirty) {
            return union;
        }
        union = computeUnion();
        unionDirty = false;
        return union;
    }

    private float[] computeUnion() {
        float[] u = null;
        for (int l = 0; l < Terrain.LAYERS; l++) {
            if (vCount[l] == 0) {
                continue;
            }
            float[] b = bounds[l];
            if (b == null) {
                return null;
            }
            if (u == null) {
                u = b.clone();
            } else {
                for (int k = 0; k < 3; k++) {
                    u[k] = Math.min(u[k], b[k]);
                    u[k + 3] = Math.max(u[k + 3], b[k + 3]);
                }
            }
        }
        return u;
    }

    SectionData() {
        java.util.Arrays.fill(iStart, -1);
        java.util.Arrays.fill(skipMask, -1);
    }

    boolean empty() {
        for (int c : vCount) {
            if (c != 0) {
                return false;
            }
        }
        return true;
    }
}
