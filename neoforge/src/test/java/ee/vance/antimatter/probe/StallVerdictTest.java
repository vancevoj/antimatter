package ee.vance.antimatter.probe;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** GPU stall self-healing: what counts as a GPU stall, and what later launches keep off. */
class StallVerdictTest {
    private static final long S = StallVerdict.SEC;
    private static final String KEY = "Mesa Intel(R) Graphics (MTL) / 4.6 (Core Profile) Mesa 26.1.2-1";
    private static final String PAGE = "terrain.pageDraws";
    private static final String OCC = "terrain.occlusion";

    @Test
    void theLaptopHangCounts() {
        // i915 hang: 20 s inside the driver waiting, the render thread asleep almost all of it
        assertNull(StallVerdict.notGpu(20 * S, S, 300_000_000L, "GL11C.nglGetTexImage", true, false, false, false, false));
        assertNull(StallVerdict.notGpu(2 * S, S, 100_000_000L, "GLFW.glfwSwapBuffers", true, false, false, false, false));
    }

    @Test
    void aHangAtTheFirstWorldFramesCounts() {
        // the laptop: glfwSwapBuffers held 20 s at the first world frame, inside the join window
        assertNull(StallVerdict.notGpu(5 * S, S, 10_000_000L, "GLFW.glfwSwapBuffers", true, false, true, false, false));
        assertNull(StallVerdict.notGpu(20 * S, 3 * S, 0, "GLFW.glfwSwapBuffers", true, false, true, false, false));
        // the same frame first drew the terrain shader variants (r17: the first stall was skipped for that)
        assertNull(StallVerdict.notGpu(5 * S, S, 0, "GLFW.glfwSwapBuffers", true, false, true, true, false));
    }

    @Test
    void aDraggedWindowIsNoHungGraphicsCard() {
        // Windows: the thread that owns the window waits, asleep, for as long as the player holds its title bar or edge
        for (String call : new String[]{"GLFW.glfwPollEvents", "GLFW.glfwWaitEventsTimeout", "SDLEvents.nSDL_PollEvent", "SDLEvents.SDL_PumpEvents"}) {
            assertNotNull(StallVerdict.notGpu(20 * S, 19 * S, 0, call, true, false, false, false, false), call);
        }
    }

    @Test
    void theCallIsNamedByItsOwnClassNotByTheCarrier() {
        StackTraceElement game = new StackTraceElement("com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder", "awaitSubmitCompletion", "VulkanCommandEncoder.java", 36);
        // a native method on Java 21, a call through Java's foreign functions (no native method) on Java 25
        for (int line : new int[]{-2, 412}) {
            StackTraceElement carrier = new StackTraceElement("org.lwjgl.system.JNI", "invokePPJI", "JNI.java", line);
            assertEquals("VK12.nvkWaitSemaphores", StallWatch.driverCall(new StackTraceElement[]{carrier,
                    new StackTraceElement("org.lwjgl.vulkan.VK12", "nvkWaitSemaphores", "VK12.java", 1), game}));
            assertEquals("SDLEvents.nSDL_PollEvent", StallWatch.driverCall(new StackTraceElement[]{carrier,
                    new StackTraceElement("org.lwjgl.sdl.SDLEvents", "nSDL_PollEvent", "SDLEvents.java", 700), game}));
        }
        assertEquals("GLFW.glfwPollEvents", StallWatch.driverCall(new StackTraceElement[]{new StackTraceElement("org.lwjgl.glfw.GLFW", "glfwPollEvents", "GLFW.java", -2), game}));
        assertNull(StallWatch.driverCall(new StackTraceElement[]{new StackTraceElement("org.lwjgl.system.MemoryUtil", "memCopy", "MemoryUtil.java", 9), game}));
        assertNull(StallWatch.driverCall(new StackTraceElement[]{game}));
    }

    @Test
    void aTenSecondHoldOnHardwareIsAReset() {
        org.junit.jupiter.api.Assertions.assertTrue(StallVerdict.hang(20 * S, false));
        org.junit.jupiter.api.Assertions.assertFalse(StallVerdict.hang(8 * S, false));
        org.junit.jupiter.api.Assertions.assertFalse(StallVerdict.hang(60 * S, true), "software renderer");
    }

    @Test
    void compileWorkDoesNotCountUnlessLongOnHardware() {
        assertNotNull(StallVerdict.notGpu(3 * S, S, 0, "GLFW.glfwSwapBuffers", true, false, false, true, false), "hardware, under 5 s");
        assertNotNull(StallVerdict.notGpu(30 * S, S, 0, "GLFW.glfwSwapBuffers", true, false, false, true, true), "llvmpipe compiles in draws");
        assertNull(StallVerdict.notGpu(6 * S, S, 0, "GLFW.glfwSwapBuffers", true, false, false, true, false));
    }

    @Test
    void cpuWorkAndEverythingElseDoesNot() {
        // llvmpipe under load: the "driver" is the CPU rasterising
        assertNotNull(StallVerdict.notGpu(3 * S, S, 2_900_000_000L, "GL11C.nglDrawElements", true, false, false, false, false));
        assertNotNull(StallVerdict.notGpu(2 * S, S, 1_100_000_000L, "GL11C.nglDrawElements", true, false, false, false, false));
        assertNotNull(StallVerdict.notGpu(S, S, 0, "GL11C.nglDrawElements", true, false, false, false, false), "too short");
        assertNotNull(StallVerdict.notGpu(5 * S, S, 0, null, true, false, false, false, false), "not in the driver");
        assertNotNull(StallVerdict.notGpu(5 * S, S, 0, "GL20C.nglLinkProgram", true, false, false, false, false), "shader link");
        assertNotNull(StallVerdict.notGpu(5 * S, S, 0, "GL20C.nglCompileShader", true, false, false, false, false), "shader compile");
        assertNotNull(StallVerdict.notGpu(5 * S, S, 0, "GLFW.glfwSwapBuffers", false, false, false, false, false), "unfocused");
        assertNotNull(StallVerdict.notGpu(5 * S, S, 0, "GLFW.glfwSwapBuffers", true, true, false, false, false), "minimized");
        assertNotNull(StallVerdict.notGpu(4 * S, S, 0, "GLFW.glfwSwapBuffers", true, false, true, false, false), "right after a join or reload, under 5 s");
        assertNotNull(StallVerdict.notGpu(20 * S, S, 0, "GLFW.glfwSwapBuffers", true, false, true, false, true), "right after a join on a software renderer");
        assertNotNull(StallVerdict.notGpu(6 * S, S, 900_000_000L, "GL11C.nglDrawElements", true, false, true, false, false), "join window, CPU work");
        assertNotNull(StallVerdict.notGpu(5 * S, S, -1, "GLFW.glfwSwapBuffers", true, false, false, false, false), "CPU time unknown");
    }

    @Test
    void softwareRenderers() {
        assertTrue(StallVerdict.software("llvmpipe (LLVM 19.1.7, 256 bits)"));
        assertTrue(StallVerdict.software("softpipe"));
        assertTrue(StallVerdict.software("Google SwiftShader"));
        assertTrue(StallVerdict.software("lavapipe"));
        assertFalse(StallVerdict.software("Mesa Intel(R) Graphics (MTL)"));
        assertFalse(StallVerdict.software("NVIDIA GeForce RTX 4060/PCIe/SSE2"));
    }

    @Test
    void softwareNeverRemembers() {
        Properties p = new Properties();
        StallVerdict.Memory m = new StallVerdict.Memory(p, "llvmpipe / 4.6");
        for (int session = 0; session < 3; session++) {
            m.stall(PAGE, "stall", false, true);
            m.stall(PAGE, "reset", true, true);
        }
        assertTrue(p.isEmpty());
        // a file written before this rule: forgotten, nothing off
        p.setProperty("llvmpipe / 4.6", PAGE);
        List<String> log = new ArrayList<>();
        assertTrue(m.launch(true, log).isEmpty());
        assertFalse(p.containsKey("llvmpipe / 4.6"));
        assertEquals(1, log.size());
    }

    @Test
    void twoSessionsThenThreeLaunchesThenOneRetry() {
        Properties p = new Properties();
        StallVerdict.Memory m = new StallVerdict.Memory(p, KEY);
        List<String> log = new ArrayList<>();
        // session 1: a stall steps page draws aside, for this session only
        assertTrue(m.launch(false, log).isEmpty());
        m.stall(PAGE, "stall 1", false, false);
        assertTrue(m.ids("").isEmpty());
        // session 2: nothing off at launch; the same path stalls again: remembered
        assertTrue(m.launch(false, log).isEmpty());
        m.stall(PAGE, "stall 2", false, false);
        assertEquals(List.of(PAGE), new ArrayList<>(m.ids("")));
        assertTrue(m.strikes().isEmpty());
        // three launches off
        for (int i = 0; i < StallVerdict.Memory.LAUNCHES; i++) {
            assertEquals(List.of(PAGE), m.launch(false, log), "launch " + (i + 1));
        }
        // the fourth tries again once
        assertTrue(m.launch(false, log).isEmpty());
        assertEquals(List.of(PAGE), new ArrayList<>(m.ids(".retry")));
        // that launch had no stall: the next one keeps it on and clears the retry
        assertTrue(m.launch(false, log).isEmpty());
        assertTrue(m.ids(".retry").isEmpty());
        assertTrue(m.ids("").isEmpty());
    }

    @Test
    void aStallOnItsRetryRemembersAtOnce() {
        Properties p = new Properties();
        StallVerdict.Memory m = new StallVerdict.Memory(p, KEY);
        List<String> log = new ArrayList<>();
        m.stall(PAGE, "a", false, false);
        m.stall(PAGE, "b", false, false);
        for (int i = 0; i <= StallVerdict.Memory.LAUNCHES; i++) {
            m.launch(false, log);
        }
        assertEquals(List.of(PAGE), new ArrayList<>(m.ids(".retry")));
        m.stall(PAGE, "again", false, false);
        assertEquals(List.of(PAGE), m.launch(false, log));
    }

    @Test
    void aConfirmedResetRemembersAtOnceAndStrikesArePerPath() {
        Properties p = new Properties();
        StallVerdict.Memory m = new StallVerdict.Memory(p, KEY);
        m.stall(PAGE, "stall", false, false);
        m.stall(OCC, "reset", true, false);
        assertEquals(List.of(OCC), m.launch(false, new ArrayList<>()));
        assertEquals(1, m.strikes().get(PAGE));
        // another GPU and driver keeps its own record
        StallVerdict.Memory other = new StallVerdict.Memory(p, "NVIDIA / 4.6");
        assertTrue(other.launch(false, new ArrayList<>()).isEmpty());
    }

    @Test
    void anOldFileStillLoads() {
        // the first version wrote only the list and why
        Properties p = new Properties();
        p.setProperty(KEY, PAGE);
        p.setProperty(KEY + ".why", "old");
        StallVerdict.Memory m = new StallVerdict.Memory(p, KEY);
        assertEquals(List.of(PAGE), m.launch(false, new ArrayList<>()));
        assertEquals("1", p.getProperty(KEY + ".launches"));
    }
}
