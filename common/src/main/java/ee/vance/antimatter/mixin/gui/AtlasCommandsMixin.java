package ee.vance.antimatter.mixin.gui;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only install client commands when our renderer can handle them. */
@Mixin(Minecraft.class)
abstract class AtlasCommandsMixin {
    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void antimatter$atlasCommands(CallbackInfo ci) {
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class,
                e -> ee.vance.antimatter.client.ClientSetup.registerAtlas(e.getDispatcher()));
    }
}
