package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.item.properties.select.LocalTime;
import org.spongepowered.asm.mixin.Mixin;

/** The calendar behind chests at Christmas and the like is one object for all cores. */
@Mixin(LocalTime.class)
abstract class LocalTimeCrowdMixin {
    @WrapMethod(method = "update")
    private String antimatter$one(Operation<String> game) {
        synchronized (this) {
            return game.call();
        }
    }
}
