package ee.vance.antimatter.plain.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface FrustumAccess {
    @Accessor("cullingFrustum") Frustum antimatter$view();
}
