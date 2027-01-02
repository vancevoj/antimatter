package rip.antimatter.land;

import java.nio.FloatBuffer;

/**
 * What is looked at closely: with the zoom or any other narrow field of view. In this part of the picture, and nowhere else, the land is made of single
 * blocks as far as one of them is as large as a pixel, whatever detail was chosen. Everything around it stays as it is without a zoom, and so does what it costs.
 */
final class LandScope {
    /** From this on the view counts as closer than usual: drawing a bow or running changes it less. */
    private static final double CLOSER = 1.3;
    /** Somebody who plays with a narrower field of view than this looks closely all the time. */
    private static final double NARROW = 50;
    /** A column may be this wide on the screen, in pixels, before it is split. */
    static final double SHARP = 1.5;
    /** Where that would be too many pieces, columns get wider, up to what they are without a zoom. */
    static final double BLUNT = 100;
    /** So much of the picture beside its edges is made too, in halves of it: one looks about while zoomed. */
    private static final float ASIDE = .25F;
    /** After a turn by this part of half the picture there is another one. */
    private static final double TURN = .15;

    private final LandClip view = new LandClip();
    final double perBlock, lookX, lookY, lookZ;
    /** Half of the picture's width or height, whichever is more, as the tangent of its angle. */
    final double half;
    final int most;
    /** How wide a column may be now, so that there are not too many pieces. Kept from choice to choice, else pieces at the limit would come and go. */
    double columns = SHARP;

    /**
     * @param model    the turn of the eye, the eye at 0
     * @param perBlock pixels a block covers at a distance of one block
     * @param most     so many pieces may be in it
     */
    LandScope(FloatBuffer model, FloatBuffer projection, double perBlock, int most) {
        FloatBuffer wide = FloatBuffer.allocate(16);
        for (int i = 0; i < 16; i++) wide.put(i, projection.get(i) / ((i & 3) < 2 ? 1 + ASIDE : 1));
        view.set(model, wide);
        this.perBlock = perBlock;
        this.most = most;
        double x = -model.get(2), y = -model.get(6), z = -model.get(10), l = Math.sqrt(x * x + y * y + z * z);
        lookX = x / l;
        lookY = y / l;
        lookZ = z / l;
        half = 1 / Math.min(projection.get(0), projection.get(5));
    }

    /**
     * How many pixels a block would have without looking closely.
     *
     * @param projection the second number on the diagonal of the projection: one divided by the tangent of half the field of view
     * @param fov        the player's setting
     */
    static double usual(double projection, double fov) {
        double own = 1 / Math.tan(Math.toRadians(Math.max(NARROW, fov)) / 2);
        return projection > own * CLOSER ? own : projection;
    }

    /** Whether this is nearly the same part of the land. */
    boolean still(LandScope o) {
        double cos = lookX * o.lookX + lookY * o.lookY + lookZ * o.lookZ;
        return Math.abs(perBlock / o.perBlock - 1) < .1 && Math.acos(Math.min(1, cos)) < Math.atan(half) * TURN;
    }

    /** All measures from the eye. */
    boolean sees(double x, double low, double z, int width, double high) {
        return view.visible(x, z, width, low, high);
    }

    /** What is in the middle of the picture comes first: 1 there, a third at the edge. */
    double middle(double x, double y, double z) {
        double along = x * lookX + y * lookY + z * lookZ, all = Math.sqrt(x * x + y * y + z * z);
        if (along <= 0) return .2;
        double off = Math.sqrt(Math.max(0, all * all - along * along)) / along / half;
        return 1 / (1 + 2 * off * off);
    }
}
