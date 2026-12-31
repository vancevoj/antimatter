package ee.vance.antimatter.mixin.nameevent;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.neo.Heard;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * events.nameTags: NeoForge writes out the name of every entity in the picture, team colours, hover text and all, in
 * every frame, to ask its listeners whether a tag may be shown. Nobody listens and the tag is not shown: no name.
 */
@Mixin(EntityRenderer.class)
abstract class NameAskedMixin<T extends Entity, S extends EntityRenderState> {
    @Unique private static final Heard antimatter$asked = new Heard(RenderNameTagEvent.CanRender.class);

    @Shadow
    protected abstract boolean shouldShowName(T entity, double distance);

    @WrapOperation(method = "extractNameTags", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;getNameTag(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/network/chat/Component;"))
    private Component antimatter$name(EntityRenderer<T, S> self, Entity entity, Operation<Component> game, @Local(argsOnly = true) S state) {
        @SuppressWarnings("unchecked") T e = (T) entity;
        if (Feature.EVENTS_NAME_TAGS.on() && !antimatter$asked.now() && !shouldShowName(e, state.distanceToCameraSq)) return CommonComponents.EMPTY;
        return game.call(self, entity);
    }
}
