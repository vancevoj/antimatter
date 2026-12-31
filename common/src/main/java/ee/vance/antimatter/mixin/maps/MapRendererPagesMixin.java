package ee.vance.antimatter.mixin.maps;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.modern.MapPages;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.client.resources.MapTextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** render.mapAtlas: maps in frames and in the hand come from a shared page (see {@link MapPages}). */
@Mixin(MapRenderer.class)
abstract class MapRendererPagesMixin {
    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/MapTextureManager;prepareMapTexture(Lnet/minecraft/world/level/saveddata/maps/MapId;Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;)Lnet/minecraft/resources/Identifier;"))
    private Identifier antimatter$page(MapTextureManager textures, MapId id, MapItemSavedData data, Operation<Identifier> game, @Local(argsOnly = true) MapRenderState state) {
        MapPages.Cell c = state.antimatter$paged ? MapPages.cell(id, data) : null;
        state.antimatter$cell = c;
        return c != null ? c.location() : game.call(textures, id, data);
    }

    @WrapOperation(method = "submit", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitCustomGeometry(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer;)V"))
    private void antimatter$quad(SubmitNodeCollector out, PoseStack poses, RenderType type, SubmitNodeCollector.CustomGeometryRenderer quad, Operation<Void> game, @Local(argsOnly = true) MapRenderState state, @Local(argsOnly = true) int light) {
        MapPages.Cell c = state.antimatter$cell;
        game.call(out, poses, type, c != null ? c.quad(light) : quad);
    }
}
