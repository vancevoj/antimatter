package ee.vance.antimatter.mixin.terrain;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** Check the active layer list, including additions made after renderer construction. */
@Mixin(LivingEntityRenderer.class)
public interface LivingLayersAccess {
    @Accessor("layers")
    List<?> antimatter$livingLayers();
}
