package net.minecraft.client;

/** Later versions' view of the frame clock; Antimatter's own, answered from this version's timer. */
public interface DeltaTracker {
    float getGameTimeDeltaTicks();

    float getGameTimeDeltaPartialTick(boolean runsWhileFrozen);

    float getRealtimeDeltaTicks();
}
