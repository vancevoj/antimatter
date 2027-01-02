package rip.antimatter.mixin.replay;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only install client commands when our renderer can handle them. */
@Mixin(Minecraft.class)
abstract class ReplaySetupMixin {
    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void antimatter$replaySetup(CallbackInfo ci) {
        rip.antimatter.replay.ReplayClient.init();
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, e ->
                e.getDispatcher().register(net.minecraft.commands.Commands.literal("antimatter")
                        .then(rip.antimatter.replay.ReplayClient.command())));
    }
}
