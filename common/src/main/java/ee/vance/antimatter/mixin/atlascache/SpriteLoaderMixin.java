package ee.vance.antimatter.mixin.atlascache;

import ee.vance.antimatter.boot.stage.AtlasCache;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Atlas stage cache: a stored stitch result for exactly these inputs replaces the load, a fresh one is stored. */
@Mixin(SpriteLoader.class)
public abstract class SpriteLoaderMixin {
    @Shadow
    @Final
    private ResourceLocation location;
    @Shadow
    @Final
    private int maxSupportedTextureSize;
    @Shadow
    @Final
    private int minWidth;
    @Shadow
    @Final
    private int minHeight;

    @Inject(method = "loadAndStitch(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/ResourceLocation;ILjava/util/concurrent/Executor;Ljava/util/Collection;)Ljava/util/concurrent/CompletableFuture;",
            at = @At("HEAD"), cancellable = true)
    private void antimatter$cached(ResourceManager rm, ResourceLocation info, int mip, Executor executor, Collection<MetadataSectionSerializer<?>> sections,
                                   CallbackInfoReturnable<CompletableFuture<SpriteLoader.Preparations>> cir) {
        try {
            CompletableFuture<SpriteLoader.Preparations> f = AtlasCache.load((SpriteLoader) (Object) this, location, maxSupportedTextureSize, minWidth, minHeight,
                    rm, info, mip, executor, sections);
            if (f != null) {
                cir.setReturnValue(f);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_ATLAS_CACHE, t);
        }
    }
}
