package ee.vance.antimatter.plain.mixin;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.VanillaPackResourcesBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fabric's loader does not read a mod's texts and shaders by itself: they join the game's own resources. Here and not in PreLaunch, where it was once: that loaded a class of the game while
 * other mods had still to add their patches, and for one that adds them late (Essential) that was the end of it.
 */
@Mixin(VanillaPackResourcesBuilder.class)
abstract class AssetsMixin {
    @Inject(method = "applyDevelopmentConfig", at = @At("RETURN"))
    private void antimatter$assets(CallbackInfoReturnable<VanillaPackResourcesBuilder> ci) {
        for (String id : new String[]{"antimatter", "antimatter_shaders"}) {
            FabricLoader.getInstance().getModContainer(id).flatMap(m -> m.findPath("assets"))
                    .ifPresent(p -> ((VanillaPackResourcesBuilder) (Object) this).pushAssetPath(PackType.CLIENT_RESOURCES, p).exposeNamespace(id));
        }
    }
}
