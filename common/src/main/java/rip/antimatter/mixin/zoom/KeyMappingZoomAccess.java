package rip.antimatter.mixin.zoom;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(KeyMapping.class)
public interface KeyMappingZoomAccess {
    @Accessor("ALL")
    static Map<String, KeyMapping> antimatter$all() {
        throw new AssertionError();
    }
}
