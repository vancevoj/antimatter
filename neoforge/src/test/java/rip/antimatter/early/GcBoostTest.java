package rip.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The dry check runs the real JVM of this build with the relaunch's flags. */
class GcBoostTest {
    private static final String JAVA = ProcessHandle.current().info().command().orElse("java");
    private static final List<String> ZGC = List.of("-XX:+UseZGC", "-XX:+ZGenerational", "-Dantimatter.gc.relaunched=x");

    @Test
    void launcherG1TuningIsAcceptedUnderZgc() {
        // GDLauncher's default G1 set, less -XX:+UseG1GC itself
        List<String> gdl = List.of("-Xmx2g", "-XX:+ParallelRefProcEnabled", "-XX:MaxGCPauseMillis=200", "-XX:+UnlockExperimentalVMOptions",
                "-XX:+DisableExplicitGC", "-XX:G1NewSizePercent=20", "-XX:G1MaxNewSizePercent=60", "-XX:G1HeapRegionSize=16M",
                "-XX:G1ReservePercent=15", "-XX:G1HeapWastePercent=5", "-XX:G1MixedGCCountTarget=4", "-XX:InitiatingHeapOccupancyPercent=15",
                "-XX:G1MixedGCLiveThresholdPercent=90", "-XX:G1RSetUpdatingPauseTimePercent=5", "-XX:SurvivorRatio=32",
                "-XX:+PerfDisableSharedMem", "-XX:MaxTenuringThreshold=1", "-XX:MaxDirectMemorySize=6G", "-Dfile.encoding=UTF-8");
        assertNull(GcBoost.dryCheck(JAVA, ZGC, gdl));
    }

    @Test
    void twoCollectorsAreRefused() {
        assertNotNull(GcBoost.dryCheck(JAVA, ZGC, List.of("-XX:+UseG1GC")));
    }

    @Test
    void unknownFlagsAreRefused() {
        assertNotNull(GcBoost.dryCheck(JAVA, ZGC, List.of("-XX:+NoSuchFlagAtAll")));
    }

    /** ZGC fills the heap up to its limit: only where the computer keeps enough memory for everything else. */
    @Test
    void onlyWithRoomForTheRest() {
        long mib = 1 << 20;
        assertTrue(GcBoost.fits(16384 * mib, 4096 * mib));
        assertTrue(GcBoost.fits(8192 * mib, 2560 * mib));
        assertFalse(GcBoost.fits(8192 * mib, 6016 * mib));
        assertFalse(GcBoost.fits(7751 * mib, 4096 * mib));
        assertTrue(GcBoost.fits(-1, 6016 * mib));
    }
}
