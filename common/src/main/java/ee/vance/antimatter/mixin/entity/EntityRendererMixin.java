package ee.vance.antimatter.mixin.entity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.entity.LazyComponent;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * NeoForge builds every rendered entity's full display name every frame (team formatting copy, hover event, UUID
 * string) to construct RenderNameTagEvent, before checking whether a tag will be shown. Vanilla only builds it when
 * the tag is drawn. Hand the event a lazy component instead: listeners and the tag renderer still get the exact same
 * text when they read it; nobody pays when nobody reads it.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getDisplayName()Lnet/minecraft/network/chat/Component;"))
    private Component antimatter$lazyName(Entity entity, Operation<Component> original) {
        if (!Feature.LAZY_NAMES.on()) {
            return original.call(entity);
        }
        return new LazyComponent(entity, original);
    }
}
