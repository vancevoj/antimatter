package rip.antimatter.land;

/** The place the rules of a world's surface are asked for (the game's own SurfaceRules.Context). */
public interface LandRules {
    /** The ground at y, so many blocks thick, under water up to {@code water}, or Integer.MIN_VALUE: none. */
    void antimatter$ask(int x, int y, int z, int thick, int water);
}
