package ee.vance.antimatter.mixin.capes;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.capes.PlayerCapes;
import ee.vance.antimatter.core.Config;
import net.minecraft.client.player.AbstractClientPlayer;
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
    /** The cape's texture, asked for twice: whether there is one, then which. */
    @ModifyExpressionValue(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;getCloakTextureLocation()Lnet/minecraft/resources/ResourceLocation;"))
    private ResourceLocation antimatter$cape(ResourceLocation original, @Local(argsOnly = true) AbstractClientPlayer player) {
        if (!Config.showCapes || player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) return original;
        return PlayerCapes.skin(player.getUUID(), new PlayerSkin(null, null, original, null, null, true)).capeTexture();
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderType;entitySolid(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;"))
    private RenderType antimatter$cutout(ResourceLocation texture, Operation<RenderType> original) {
        return texture.getNamespace().equals("antimatter") && texture.getPath().startsWith("capes/")
                ? RenderType.entityCutout(texture) : original.call(texture);
    }
}
