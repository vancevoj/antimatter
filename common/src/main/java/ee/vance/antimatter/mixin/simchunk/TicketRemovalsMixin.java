package ee.vance.antimatter.mixin.simchunk;

import ee.vance.antimatter.sim.ChunkAccess;
import net.minecraft.world.level.TicketStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** sim.chunkAccess: counts whenever tickets are taken away or grow older (starts at 1: nothing remembered is ever 0). */
@Mixin(TicketStorage.class)
public abstract class TicketRemovalsMixin implements ChunkAccess.Tickets {
    @Unique private long am$removals = 1;

    @Override
    public long am$removals() {
        return this.am$removals;
    }

    // A boolean method needs its own callback. Mixing it with the two void methods left it unpatched.
    @Inject(method = "removeTicket(JLnet/minecraft/server/level/Ticket;)Z", at = @At("HEAD"), require = 1)
    private void am$removedOne(CallbackInfoReturnable<Boolean> cir) {
        this.am$removals++;
    }

    @Inject(method = {"removeTicketIf", "replaceTicketLevelOfType"}, at = @At("HEAD"), require = 2)
    private void am$removed(CallbackInfo ci) {
        this.am$removals++;
    }
}
