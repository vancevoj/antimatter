package rip.antimatter.land;

import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * What is looked at closely: with the zoom, a spyglass or any other narrow field of view. In this part of the picture, and nowhere else, the land is made of single
 * blocks as far as one of them is as large as a pixel, whatever detail was chosen. Everything around it stays as it is without a zoom, and so does what it costs.
 */
final class LandScope {
    /** From this on the view counts as closer than usual: drawing a bow or running changes it less. */
    static final double CLOSER = 1.3;
    /** Somebody who plays with a narrower field of view than this looks closely all the time. */
    private static final double NARROW = 50;
    /** A column may be this wide on the screen, in pixels, before it is split: single blocks go on until they are three quarters of a pixel. */
    static final double SHARP = 1.5;
    /** Where that would be too many pieces, columns get wider, up to what they are without a zoom. */
    static final double BLUNT = 100;
    /** So much of the picture beside its edges is made too, in halves of it: one looks about while zoomed. */
    private static final double ASIDE = .25;
    /** After a turn by this part of half the picture there is another one. */
    private static final double TURN = .15;

    private final FrustumIntersection view;
    final double perBlock, lookX, lookY, lookZ;
    /** Half of the picture's width or height, whichever is more, as the tangent of its angle. */
    final double half;
    final int most;
    /** How wide a column may be now, so that there are not too many pieces. Kept from choice to choice, else pieces at the limit would come and go. */
    volatile double columns = SHARP;

    /**
     * @param view     projection times rotation of the eye, the eye at 0
     * @param perBlock pixels a block covers at a distance of one block
     * @param most     so many pieces may be in it
     */
    LandScope(Matrix4fc view, double perBlock, int most) {
        this.view = new FrustumIntersection(new Matrix4f().scaling((float) (1 / (1 + ASIDE)), (float) (1 / (1 + ASIDE)), 1).mul(view), false);
        this.perBlock = perBlock;
        this.most = most;
        // The third line of the turn is where one looks to. In the product it is the fourth, whichever way depth is counted.
        double x = view.m03(), y = view.m13(), z = view.m23(), l = Math.sqrt(x * x + y * y + z * z);
        lookX = x / l;
        lookY = y / l;
        lookZ = z / l;
        half = 1 / Math.sqrt(Math.min(square(view.m00()) + square(view.m10()) + square(view.m20()), square(view.m01()) + square(view.m11()) + square(view.m21())));
    }

    private static double square(double v) {
        return v * v;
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
    boolean sees(double x, double low, double z, double width, double high) {
        return view.testAab((float) x, (float) low, (float) z, (float) (x + width), (float) high, (float) (z + width));
    }

    /** What is in the middle of the picture comes first: 1 there, a third at the edge. */
    double middle(double x, double y, double z) {
        double along = x * lookX + y * lookY + z * lookZ, all = Math.sqrt(x * x + y * y + z * z);
        if (along <= 0) return .2;
        double off = Math.sqrt(Math.max(0, all * all - along * along)) / along / half;
        return 1 / (1 + 2 * off * off);
    }
}
