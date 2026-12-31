package ee.vance.antimatter.model;

/**
 * Where the camera is in the space of a thing whose pose has the camera at its origin, to leave out faces that show it
 * their back. Everything is kept times the determinant of the pose: that needs no division and no inverse, and its sign
 * turns the faces of mirrored things around by itself, as the graphics card sees them.
 */
public final class Eye {
}
