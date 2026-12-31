package ee.vance.antimatter.particle;

/** Proof state of the fast particle path (0 unproven, 1 on, -1 off). */
public final class ParticleFastState {
    private ParticleFastState() {
    }

    public static int get() {
        return ParticleFast.state;
    }

    public static void set(int s) {
        ParticleFast.state = s;
    }
}
