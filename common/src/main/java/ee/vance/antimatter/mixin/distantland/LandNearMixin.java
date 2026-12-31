package ee.vance.antimatter.mixin.distantland;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.Land;
import net.minecraft.client.Options;
import net.minecraft.server.level.ClientInformation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Asks the server for fewer chunks than the player has set when this computer cannot keep up and the server sends the land beyond them. */
@Mixin(Options.class)
abstract class LandNearMixin {
    @Inject(method = "buildPlayerInformation", at = @At("RETURN"), cancellable = true)
    private void antimatter$near(CallbackInfoReturnable<ClientInformation> cir) {
        ClientInformation i = cir.getReturnValue();
        int chunks = Feature.DISTANT_LAND.on() ? Land.near(i.viewDistance()) : i.viewDistance();
        if (chunks < i.viewDistance()) {
            cir.setReturnValue(new ClientInformation(i.language(), chunks, i.chatVisibility(), i.chatColors(), i.modelCustomisation(), i.mainHand(), i.textFilteringEnabled(), i.allowsListing(), i.particleStatus()));
        }
    }
}
