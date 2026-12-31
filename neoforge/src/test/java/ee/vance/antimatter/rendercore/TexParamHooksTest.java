package ee.vance.antimatter.rendercore;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.mixin.rendercore.TexParamCoreMixin;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Type;
import org.spongepowered.asm.mixin.injection.Inject;

import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TexParamHooksTest {
    @Test
    void everyTextureParameterOverloadHasItsOwnAuditedHandler() {
        var expected = Arrays.stream(GlStateManager.class.getDeclaredMethods())
                .filter(m -> m.getName().equals("_texParameter"))
                .map(m -> m.getName() + Type.getMethodDescriptor(m))
                .collect(Collectors.toSet());
        assertTrue(expected.contains("_texParameter(III)V"), "NativeImage uploads write the integer form");

        var hooks = Arrays.stream(TexParamCoreMixin.class.getDeclaredMethods())
                .map(m -> m.getAnnotation(Inject.class))
                .filter(Objects::nonNull)
                .filter(h -> h.require() == -1 && h.method().length == 1)
                .map(h -> h.method()[0])
                .filter(s -> s.startsWith("_texParameter"))
                .collect(Collectors.toSet());
        assertEquals(expected, hooks);
    }
}
