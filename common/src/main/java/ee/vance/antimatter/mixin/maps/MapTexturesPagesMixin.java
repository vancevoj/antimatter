package ee.vance.antimatter.mixin.maps;

import ee.vance.antimatter.modern.MapPages;
import net.minecraft.client.resources.MapTextureManager;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A map's page hears what its texture hears. */
@Mixin(MapTextureManager.class)
abstract class MapTexturesPagesMixin {
    @Inject(method = "update", at = @At("HEAD"))
    private void antimatter$changed(MapId id, MapItemSavedData data, CallbackInfo ci) {
        MapPages.changed(id, data);
    }

    @Inject(method = "resetData", at = @At("HEAD"))
    private void antimatter$clear(CallbackInfo ci) {
        MapPages.clear();
    }
}
