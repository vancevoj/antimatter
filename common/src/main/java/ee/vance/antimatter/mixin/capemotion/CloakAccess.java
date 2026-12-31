package ee.vance.antimatter.mixin.capemotion;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Whether somebody has hidden the cape's part of the model. */
@Mixin(PlayerModel.class)
public interface CloakAccess {
    @Accessor("cloak")
    ModelPart antimatter$cloak();
}
