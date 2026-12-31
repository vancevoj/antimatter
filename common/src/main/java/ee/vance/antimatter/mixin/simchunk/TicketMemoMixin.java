package ee.vance.antimatter.mixin.simchunk;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.ChunkAccess;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.Ticket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * sim.chunkAccess: every time a chunk is asked for that is not among the last four, the game gives it a ticket for one more
 * tick. Skip only a duplicate ticket. Every lookup must still update the game's four recent entries in order.
 */
@Mixin(ServerChunkCache.class)
public abstract class TicketMemoMixin {
    @Shadow @Final private TicketStorage ticketStorage;
    /** Chunk, ticket level and the state of the tickets when it was given, one place per pair of low bits. */
    @Unique private final long[] am$chunk = new long[1024];
    @Unique private final long[] am$given = new long[1024];

    @WrapOperation(method = "getChunkFutureMainThread", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerChunkCache;addTicket(Lnet/minecraft/server/level/Ticket;Lnet/minecraft/world/level/ChunkPos;)V"))
    private void am$once(ServerChunkCache self, Ticket ticket, ChunkPos pos, Operation<Void> original) {
        if (!ChunkAccess.ready()) {
            original.call(self, ticket, pos);
            return;
        }
        long now = ((ChunkAccess.Tickets) this.ticketStorage).am$removals() << 6 | ticket.getTicketLevel(), key = pos.pack();
        int at = (pos.x() & 31) << 5 | pos.z() & 31;
        if (this.am$chunk[at] == key && this.am$given[at] == now) {
            return;
        }
        original.call(self, ticket, pos);
        this.am$chunk[at] = key;
        this.am$given[at] = now;
    }
}
