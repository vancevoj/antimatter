package ee.vance.antimatter.mixin.clienttick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.modern.TickPackets;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;

/** One client tick, from its first packet to its last. */
@Mixin(Minecraft.class)
abstract class TickPacketsMixin {
    @WrapMethod(method = "tick")
    private void antimatter$together(Operation<Void> original) {
        TickPackets.begin((Minecraft) (Object) this);
        try {
            original.call();
        } finally {
            TickPackets.end();
        }
    }
}
