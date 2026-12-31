package ee.vance.antimatter.mixin.instant;

import net.minecraft.client.renderer.PanoramaRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PanoramaRenderer.class)
public interface PanoramaRendererAccess {
    @Accessor("spin")
    float antimatter$spin();

    @Accessor("spin")
    void antimatter$setSpin(float spin);
}
