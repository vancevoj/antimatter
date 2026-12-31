package ee.vance.antimatter.mixin.maps;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Maps in the hand are drawn from pages. The cartography table and anybody else gets the map's own texture. */
@Mixin(net.minecraft.client.player.FirstPersonHandsAndItems.class)
abstract class HandMapMixin {
    @WrapOperation(method = "extractMapRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/MapRenderer;extractRenderState(Lnet/minecraft/world/level/saveddata/maps/MapId;Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;Lnet/minecraft/client/renderer/state/MapRenderState;)V"))
    private void antimatter$paged(MapRenderer maps, MapId id, MapItemSavedData data, MapRenderState state, Operation<Void> game) {
        state.antimatter$paged = true;
        game.call(maps, id, data, state);
    }
}
