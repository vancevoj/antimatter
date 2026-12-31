package ee.vance.antimatter.api;

import ee.vance.antimatter.land.Land;

import java.nio.ByteBuffer;

/**
 * Distant land for a renderer that is not the game's own: Antimatter Shaders draws it with the programs of a shader pack. It says
 * how it wants the land; the land says what is to be drawn in this frame. Render thread, except where it says otherwise.
 */
public final class LandBridge {
    /** Corners on the graphics card, 16 bytes each, four for a rectangle (LandVertices says what is in them). */
    public interface Mesh {
        /** The buffer is only valid during the call. */
        void upload(ByteBuffer corners, int count);

        void close();
    }

    /** Whoever draws the world while a shader pack is on. */
    public interface Painter {
        /** The pack takes the land as meshes. Otherwise it gets a finished picture with its depth ({@link #picture}), or none. */
        boolean meshes();

        /** The land lies in the same depth as everything else, so the view has to reach to its end. */
        boolean joined();

        /** Sky light in the lower four bits of the light, and the light of blocks above. */
        boolean skyLow();

        Mesh mesh();
    }

    /** Takes the draws of a frame, near to far. */
    public interface Draws {
        /**
         * @param x     the mesh's corner in the world, in blocks; heights in it count from {@code y}
         * @param first the first corner to draw, {@code count} of them
         */
        void mesh(Mesh m, int x, int y, int z, int first, int count);
    }

    /** The land's own clip planes, for a pack that has the land in a depth of its own. */
    public static final float NEAR = 1;
    private static volatile Painter painter;

    private LandBridge() {
    }

    /** Null: packs do without the land. */
    public static void painter(Painter p) {
        painter = p;
    }

    public static Painter painter() {
        return painter;
    }

    /** The player wants distant land and this world has a horizon, with or without a pack. Any thread. */
    public static boolean here() {
        return Land.here();
    }

    /** The player wants distant land wherever there is a horizon: what {@link #here} will say in most worlds, before one is there. */
    public static boolean wished() {
        return Land.wished();
    }

    /** How far it goes at the moment, in blocks. */
    public static int range() {
        return Land.range();
    }

    public static float far() {
        return range() * 1.5f;
    }

    /** Hands over what is in view: everything light does not go through, or the water. False when there is nothing. */
    public static boolean draw(boolean water, Draws to) {
        return Land.draw(water, to);
    }

    /**
     * Minecraft 1.21.1, for packs that know nothing of distant land: the land of this frame as the game would show it, without fog. Returns
     * the numbers of its colour and its depth texture (OpenGL's usual depth between {@link #NEAR} and {@link #far()}), or null.
     */
    public static int[] picture() {
        return ee.vance.antimatter.land.LandHooks.picture();
    }
}
