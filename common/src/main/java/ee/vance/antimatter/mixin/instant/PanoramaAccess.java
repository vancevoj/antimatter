package ee.vance.antimatter.mixin.instant;

import net.minecraft.client.renderer.PanoramaRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PanoramaRenderer.class)
public interface PanoramaAccess {
    @Accessor("spin")
    void antimatter$startAngle(float angle);
}
