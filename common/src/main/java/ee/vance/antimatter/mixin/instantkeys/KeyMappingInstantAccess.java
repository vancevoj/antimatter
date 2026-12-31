package ee.vance.antimatter.mixin.instantkeys;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** Pending clicks of every key, so a screen key is only handled early when nothing else waits for the tick. */
@Mixin(KeyMapping.class)
public interface KeyMappingInstantAccess {
    @Accessor("ALL")
    static Map<String, KeyMapping> antimatter$all() {
        throw new AssertionError();
    }

    @Accessor("clickCount")
    int antimatter$clickCount();
}
