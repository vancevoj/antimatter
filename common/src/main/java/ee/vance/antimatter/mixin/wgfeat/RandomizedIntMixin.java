package ee.vance.antimatter.mixin.wgfeat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.stateproviders.RandomizedIntStateProvider;
import org.spongepowered.asm.mixin.Mixin;

/** Remembers the property it found last between asking and using it (vines): one thread at a time per provider. */
@Mixin(RandomizedIntStateProvider.class)
public abstract class RandomizedIntMixin {
    @WrapMethod(method = "getState")
    private BlockState antimatter$alone(LevelAccessor level, RandomSource random, BlockPos pos, Operation<BlockState> game) {
        synchronized (this) {
            return game.call(level, random, pos);
        }
    }
}
