package ee.vance.antimatter.probe;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WorkerTest {
    private static StackTraceElement at(String cls, String method) {
        return new StackTraceElement(cls, method, null, -1);
    }

    private static final StackTraceElement GAME = at("net.minecraft.client.renderer.LevelRenderer", "renderEntity");

    static {
        Forensics.registerMod("crowdmod", Set.of("com.example.crowd"));
        Forensics.registerMod("wrapper", Set.of("com.example.wrap"));
        Forensics.registerMod("fabric-rendering-v1", Set.of("net.fabricmc.fabric.impl.rendering"));
    }

    @Test
    void theModOnTopWorks() {
        assertEquals("crowdmod", Forensics.worker(new StackTraceElement[]{at("java.util.HashMap", "get"), at("com.example.crowd.Model", "render"), GAME}));
        assertEquals("wrapper", Forensics.worker(new StackTraceElement[]{at("java.util.HashMap", "get"), at("net.minecraft.client.Minecraft", "handler$abc000$wrapper$tick"), GAME}));
        assertNull(Forensics.worker(new StackTraceElement[]{GAME}));
    }

    @Test
    void oneThatPassedTheCallOnDoesNot() {
        StackTraceElement bridge = at("net.minecraft.client.renderer.GameRenderer", "mixinextras$bridge$renderLevel$12"), wraps = at("net.minecraft.client.renderer.GameRenderer", "wrapOperation$abc000$wrapper$level");
        assertNull(Forensics.worker(new StackTraceElement[]{GAME, bridge, wraps, GAME}));
        assertEquals("crowdmod", Forensics.worker(new StackTraceElement[]{GAME, bridge, wraps, GAME, at("com.example.crowd.Screen", "draw"), GAME}));
        assertEquals("crowdmod", Forensics.worker(new StackTraceElement[]{at("com.example.crowd.Model", "render"), GAME, bridge, wraps, GAME}));
    }

    @Test
    void theLoadersOwnAreNotMods() {
        assertNull(Forensics.worker(new StackTraceElement[]{at("net.fabricmc.fabric.impl.rendering.Hooks", "call"), GAME}));
    }
}
