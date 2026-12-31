package ee.vance.antimatter.sim;

/**
 * Hopper container lookups without the duplicate entity query (feature sim.hopper, T0).
 *
 * <p>For every hopper that pulls or pushes, NeoForge's item handler hook first queries all living entities in the
 * one-block box in front of it ({@code VanillaInventoryCodeHooks.getItemHandlerAt}); when it finds no handler,
 * vanilla's own {@code getContainerAt} queries the very same box again for living container entities. An idle hopper
 * under air does both every tick. When the first query found no living entity at all and no entity has been added,
 * moved or removed since (an epoch moved by the entity manager's callbacks), the second query cannot find one either,
 * so its empty answer is given without walking the sections.
 */
public final class HopperQuery {
    public static long saved;

    private HopperQuery() {
    }
}
