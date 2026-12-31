package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.world.level.block.FlowerPotBlock;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code FlowerPotBlock}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(FlowerPotBlock.class)
public abstract class FlowerPotBlockLockMixin {
    @WrapMethod(method = "addPlant(Lnet/minecraft/resources/ResourceLocation;Ljava/util/function/Supplier;)V", require = 0)
    private void antimatter$lock(net.minecraft.resources.ResourceLocation flower, java.util.function.Supplier<? extends net.minecraft.world.level.block.Block> fullPot, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.FLOWER_POT);
        try {
            original.call(flower, fullPot);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
