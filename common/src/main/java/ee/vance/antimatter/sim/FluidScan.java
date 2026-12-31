package ee.vance.antimatter.sim;

/**
 * Entity fluid scan skip (feature sim.entityFluid, T0).
 *
 * <p>Every entity, every tick, reads the fluid state of every block its box touches to find water and lava (NeoForge's
 * {@code updateFluidHeightAndDoFluidPushing}). Almost always there is none. A chunk section's block palette lists
 * every state that may be in it; when no state in the palettes of the sections the box covers has a fluid, the scan
 * cannot find any, so it is skipped: vanilla would have found nothing and changed nothing.
 */
public final class FluidScan {
    public static long skipped, scanned;

    private FluidScan() {
    }
}
