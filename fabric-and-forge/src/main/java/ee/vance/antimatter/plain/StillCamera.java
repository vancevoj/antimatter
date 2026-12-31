package ee.vance.antimatter.plain;

import ee.vance.antimatter.core.Solo;

/**
 * Whether the camera's rotation moves out of the pose stack (mixin/CameraMatrixMixin). Before 1.20.5 other mods draw
 * with a pose stack that holds it, so it only moves when none of them is there.
 */
public final class StillCamera {
    private StillCamera() {
    }

    public static boolean on() { return Solo.alone(); }
}
