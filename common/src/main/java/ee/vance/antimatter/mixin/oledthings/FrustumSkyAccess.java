package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Vanilla's box test without an AABB object (world coordinates, as {@code isVisible}). */
@Mixin(Frustum.class)
public interface FrustumSkyAccess {
    @Invoker("cubeInFrustum")
    boolean antimatter$oledCube(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);

    @org.spongepowered.asm.mixin.gen.Accessor("matrix")
    org.joml.Matrix4f antimatter$oledMatrix();

    @org.spongepowered.asm.mixin.gen.Accessor("camX")
    double antimatter$oledCamX();

    @org.spongepowered.asm.mixin.gen.Accessor("camY")
    double antimatter$oledCamY();

    @org.spongepowered.asm.mixin.gen.Accessor("camZ")
    double antimatter$oledCamZ();
}
