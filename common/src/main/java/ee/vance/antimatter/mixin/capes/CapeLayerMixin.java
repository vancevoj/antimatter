package ee.vance.antimatter.mixin.capes;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.capes.PlayerCapes;
import ee.vance.antimatter.core.Config;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CapeLayer.class)
abstract class CapeLayerMixin {
    @ModifyExpressionValue(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;getSkin()Lnet/minecraft/client/resources/PlayerSkin;"))
    private PlayerSkin antimatter$cape(PlayerSkin original, PoseStack pose, MultiBufferSource buffers,
                                        int light, AbstractClientPlayer player) {
        if (!Config.showCapes || player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) return original;
        return PlayerCapes.skin(player.getUUID(), original);
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderType;entitySolid(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;"))
    private RenderType antimatter$cutout(ResourceLocation texture, Operation<RenderType> original) {
        return texture.getNamespace().equals("antimatter") && texture.getPath().startsWith("capes/")
                ? RenderType.entityCutout(texture) : original.call(texture);
    }
}
