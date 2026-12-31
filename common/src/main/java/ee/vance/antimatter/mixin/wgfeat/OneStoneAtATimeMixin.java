package ee.vance.antimatter.mixin.wgfeat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.spongepowered.asm.mixin.Mixin;

/**
 * The walls of strongholds and jungle temples: one object for the whole game draws the next stone, remembers it, and is
 * asked for it. Two buildings placed at the same time would take each other's stones.
 */
@Mixin(StructurePiece.class)
public abstract class OneStoneAtATimeMixin {
    @WrapMethod(method = "generateBox(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/levelgen/structure/BoundingBox;IIIIIIZLnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/levelgen/structure/StructurePiece$BlockSelector;)V")
    private void antimatter$alone(WorldGenLevel level, BoundingBox chunk, int x0, int y0, int z0, int x1, int y1, int z1, boolean skipAir, RandomSource random, StructurePiece.BlockSelector selector, Operation<Void> game) {
        synchronized (selector) {
            game.call(level, chunk, x0, y0, z0, x1, y1, z1, skipAir, random, selector);
        }
    }
}
