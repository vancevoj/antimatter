package ee.vance.antimatter.mixin.gui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.GuiItems;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** An item that looks the same as in the frame before keeps its state (see {@link GuiItems#state}). */
@Mixin(GuiGraphicsExtractor.class)
abstract class ItemStateMixin {
    private static final String ITEM = "item(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;III)V";

    @WrapOperation(method = ITEM, at = @At(value = "NEW", target = "()Lnet/minecraft/client/renderer/item/TrackingItemStackRenderState;"))
    private TrackingItemStackRenderState antimatter$kept(Operation<TrackingItemStackRenderState> game, @Local(argsOnly = true) LivingEntity owner, @Local(argsOnly = true) Level level, @Local(argsOnly = true) ItemStack stack, @Local(argsOnly = true, ordinal = 2) int seed) {
        TrackingItemStackRenderState s = GuiItems.state(stack, owner, level, seed);
        return s != null ? s : game.call();
    }

    @WrapOperation(method = ITEM, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForTopItem(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/ItemOwner;I)V"))
    private void antimatter$complete(ItemModelResolver resolver, ItemStackRenderState out, ItemStack stack, ItemDisplayContext context, Level level, ItemOwner owner, int seed, Operation<Void> game) {
        if (!GuiItems.complete(out)) game.call(resolver, out, stack, context, level, owner, seed);
    }
}
