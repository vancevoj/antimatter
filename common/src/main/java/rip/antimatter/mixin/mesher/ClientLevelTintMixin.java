package rip.antimatter.mixin.mesher;

import rip.antimatter.mesher.LevelTint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Cursor3D;
import net.minecraft.world.level.ColorResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

/**
 * terrain.mesher: during a fast section compile, the biome blend of a tint vanilla's per position cache does not hold
 * yet reads samples shared by the whole compile (LevelTint) instead of looking up its {@code (2r+1)^2} biomes again.
 * Same integer sums and divisions, so the same colour; vanilla's body stays for everything else. An overwrite (an
 * injector would allocate a callback and a boxed colour per call). Early in the order: patches of other mods go into
 * this copy of vanilla's body then. With the usual priority Mixin refuses them, and the game does not start.
 */
@Mixin(value = ClientLevel.class, priority = 500)
public abstract class ClientLevelTintMixin {
    /**
     * @author Antimatter (terrain.mesher)
     * @reason Shared blend samples during a fast section compile; vanilla's body otherwise.
     */
    @Overwrite
    public int calculateBlockTint(BlockPos blockPos, ColorResolver colorResolver) {
        ClientLevel self = (ClientLevel) (Object) this;
        int i = Minecraft.getInstance().options.biomeBlendRadius().get();
        if (i == 0) {
            return colorResolver.getColor(self.getBiome(blockPos).value(), (double) blockPos.getX(), (double) blockPos.getZ());
        } else {
            LevelTint grid = LevelTint.active();
            if (grid != null) {
                int slot = grid.slot(self, colorResolver, i);
                if (slot >= 0) {
                    return grid.blend(slot, blockPos.getX(), blockPos.getY(), blockPos.getZ());
                }
            }
            int j = (i * 2 + 1) * (i * 2 + 1);
            int k = 0;
            int l = 0;
            int i1 = 0;
            Cursor3D cursor3d = new Cursor3D(
                    blockPos.getX() - i, blockPos.getY(), blockPos.getZ() - i, blockPos.getX() + i, blockPos.getY(), blockPos.getZ() + i
            );
            BlockPos.MutableBlockPos blockpos$mutableblockpos = new BlockPos.MutableBlockPos();

            while (cursor3d.advance()) {
                blockpos$mutableblockpos.set(cursor3d.nextX(), cursor3d.nextY(), cursor3d.nextZ());
                int j1 = colorResolver.getColor(
                        self.getBiome(blockpos$mutableblockpos).value(), (double) blockpos$mutableblockpos.getX(), (double) blockpos$mutableblockpos.getZ()
                );
                k += (j1 & 0xFF0000) >> 16;
                l += (j1 & 0xFF00) >> 8;
                i1 += j1 & 0xFF;
            }

            return (k / j & 0xFF) << 16 | (l / j & 0xFF) << 8 | i1 / j & 0xFF;
        }
    }
}
