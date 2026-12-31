package ee.vance.antimatter.plain;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;

/** The frame's place between two ticks, in the outline of later versions. */
public final class FrameClock implements DeltaTracker {
    public static final FrameClock INSTANCE = new FrameClock();

    private FrameClock() {
    }

    @Override public float getGameTimeDeltaTicks() { return Minecraft.getInstance().getDeltaFrameTime(); }

    @Override public float getGameTimeDeltaPartialTick(boolean runsWhileFrozen) {
        Minecraft mc = Minecraft.getInstance();
        float running = mc.getFrameTime(); // asked in any case: who watches for reads of the clock sees this one
        return mc.pause ? mc.pausePartialTick : running;
    }

    @Override public float getRealtimeDeltaTicks() { return Minecraft.getInstance().getDeltaFrameTime(); }

    /** The first loading screen is gone. */
    static boolean loaded() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && !(mc.getOverlay() instanceof net.minecraft.client.gui.screens.LoadingOverlay);
    }

    public static boolean isLoaded() { return loaded(); }
}
