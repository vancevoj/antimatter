package net.neoforged.fml.event.lifecycle;

public final class FMLClientSetupEvent extends net.neoforged.bus.api.Event {
    /** Without a loader the setup already runs on the game thread, one step after the other. */
    public void enqueueWork(Runnable work) { work.run(); }
}
