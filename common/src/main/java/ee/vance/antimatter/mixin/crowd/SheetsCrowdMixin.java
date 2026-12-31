package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.Material;
import net.minecraft.world.level.block.entity.BannerPattern;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Two lookup tables that fill themselves on first use: one core at a time. */
@Mixin(Sheets.class)
abstract class SheetsCrowdMixin {
    @Unique private static final Object antimatter$banners = new Object();

    @WrapMethod(method = "getBannerMaterial")
    private static Material antimatter$banner(net.minecraft.resources.ResourceKey<BannerPattern> pattern, Operation<Material> original) {
        synchronized (antimatter$banners) {
            return original.call(pattern);
        }
    }

    @WrapMethod(method = "getShieldMaterial")
    private static Material antimatter$shield(net.minecraft.resources.ResourceKey<BannerPattern> pattern, Operation<Material> original) {
        synchronized (antimatter$banners) {
            return original.call(pattern);
        }
    }
}
