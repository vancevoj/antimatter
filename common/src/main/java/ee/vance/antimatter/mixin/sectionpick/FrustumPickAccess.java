package ee.vance.antimatter.mixin.sectionpick;

import net.minecraft.client.renderer.culling.Frustum;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Frustum.class)
public interface FrustumPickAccess {
    @Accessor("matrix") Matrix4f antimatter$matrix();
    @Accessor("camX") double antimatter$camX();
    @Accessor("camY") double antimatter$camY();
    @Accessor("camZ") double antimatter$camZ();
}
