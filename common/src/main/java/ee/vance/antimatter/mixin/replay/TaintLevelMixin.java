package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * Sentinels on the level: clocks and weather (animation), and world reads at other positions (a cached renderer that
 * read a neighbour is invalidated when that neighbour changes). Hot on the server thread too: no allocation.
 */
@Mixin(Level.class)
public abstract class TaintLevelMixin {
    @ModifyReturnValue(require = 0, method = "getGameTime", at = @At("RETURN"))
    private long antimatter$gameTime(long v) {
        if (Taint.on) {
            Taint.read(Site.LEVEL_GAME_TIME, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getDayTime", at = @At("RETURN"))
    private long antimatter$dayTime(long v) {
        if (Taint.on) {
            Taint.read(Site.LEVEL_DAY_TIME, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getRainLevel", at = @At("RETURN"))
    private float antimatter$rain(float v, @Local(argsOnly = true) float pt) {
        if (Taint.on) {
            Taint.read(Site.LEVEL_RAIN, (Object) this, pt, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getThunderLevel", at = @At("RETURN"))
    private float antimatter$thunder(float v, @Local(argsOnly = true) float pt) {
        if (Taint.on) {
            Taint.read(Site.LEVEL_THUNDER, (Object) this, pt, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getBlockState", at = @At("RETURN"))
    private BlockState antimatter$state(BlockState v, @Local(argsOnly = true) BlockPos pos) {
        if (Taint.on) {
            Taint.blockRead(pos);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getBlockEntity", at = @At("RETURN"))
    private BlockEntity antimatter$be(BlockEntity v, @Local(argsOnly = true) BlockPos pos) {
        if (Taint.on) {
            Taint.blockRead(pos);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = {"getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;",
            "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"},
            at = @At("RETURN"))
    private List<?> antimatter$entities(List<?> v) {
        if (Taint.on) {
            Taint.mark(Taint.ENTITY | Taint.UNKEYABLE);
        }
        return v;
    }
}
