package ee.vance.antimatter.mixin.stitch;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.boot.AtlasPaint;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** The mip levels of an atlas on several cores, and the atlas painted right behind them (see {@link AtlasPaint}). */
@Mixin(SpriteLoader.class)
abstract class SpriteLoaderPaintMixin {
    @WrapOperation(method = "stitch", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;runAsync(Ljava/lang/Runnable;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> antimatter$paint(Runnable mips, Executor executor, Operation<CompletableFuture<Void>> own, @Local(name = "result") Map<Identifier, TextureAtlasSprite> result,
                                                     @Local(name = "width") int width, @Local(name = "height") int height, @Local(name = "mipLevel") int mipLevel) {
        if (!Feature.BOOT_STITCH_FAST.on()) return own.call(mips, executor);
        return AtlasPaint.start(result.values(), width, height, mipLevel, executor);
    }
}
