package ee.vance.antimatter.drc;

/** Implemented by the DRC mixin on MouseHandler: raw mouse counts not yet applied to the camera. */
public interface DrcMouse {
    double antimatter$drcDX();

    double antimatter$drcDY();
}
