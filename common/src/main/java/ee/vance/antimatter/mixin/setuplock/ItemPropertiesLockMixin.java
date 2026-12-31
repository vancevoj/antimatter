package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.client.renderer.item.ItemProperties;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code ItemProperties}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(ItemProperties.class)
public abstract class ItemPropertiesLockMixin {
    @WrapMethod(method = "register(Lnet/minecraft/world/item/Item;Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/client/renderer/item/ItemPropertyFunction;)V", require = 0)
    private static void antimatter$lock1(net.minecraft.world.item.Item item, net.minecraft.resources.ResourceLocation name, net.minecraft.client.renderer.item.ItemPropertyFunction property, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.ITEM_PROPERTIES);
        try {
            original.call(item, name, property);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }

    @WrapMethod(method = "registerGeneric(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/client/renderer/item/ItemPropertyFunction;)Lnet/minecraft/client/renderer/item/ItemPropertyFunction;", require = 0)
    private static net.minecraft.client.renderer.item.ItemPropertyFunction antimatter$lock2(net.minecraft.resources.ResourceLocation name, net.minecraft.client.renderer.item.ItemPropertyFunction property, Operation<net.minecraft.client.renderer.item.ItemPropertyFunction> original) {
        boolean held = SetupLock.enter(SetupLock.Site.ITEM_PROPERTIES_GENERIC);
        try {
            return original.call(name, property);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
