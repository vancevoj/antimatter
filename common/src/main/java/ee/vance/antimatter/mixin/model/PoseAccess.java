package ee.vance.antimatter.mixin.model;

import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A pose's trusted-normals flag (decides whether transformed normals are renormalised). */
@Mixin(PoseStack.Pose.class)
public interface PoseAccess {
    @Accessor("trustedNormals")
    boolean antimatter$trusted();

    @Accessor("trustedNormals")
    void antimatter$setTrusted(boolean trusted);
}
