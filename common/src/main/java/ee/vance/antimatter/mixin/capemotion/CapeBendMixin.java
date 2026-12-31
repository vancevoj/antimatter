package ee.vance.antimatter.mixin.capemotion;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.capes.BentCape;
import ee.vance.antimatter.capes.CapeDrawn;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The bent cape in place of the stiff one. Everything around it stays the game's: who has a cape, its picture, its material, the room for armour. */
@Mixin(CapeLayer.class)
public abstract class CapeBendMixin {
    @Unique
    private BentCape antimatter$bent;

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void antimatter$make(RenderLayerParent<?, ?> renderer, EntityModelSet models, EquipmentAssetManager equipment, CallbackInfo ci) {
        antimatter$bent = BentCape.of(models);
    }

    @ModifyArg(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;III)V"), index = 0, require = 0)
    private Model<?> antimatter$bend(Model<?> stiff, @Local(argsOnly = true) AvatarRenderState state) {
        return Feature.CAPE_PHYSICS.on() && antimatter$bent != null && ((CapeDrawn) state).antimatter$cape() != null ? antimatter$bent : stiff;
    }
}
