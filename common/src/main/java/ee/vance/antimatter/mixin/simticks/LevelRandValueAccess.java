package ee.vance.antimatter.mixin.simticks;

import ee.vance.antimatter.sim.ChunkTick;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** sim.chunkTick: the level's position LCG, read and written around random tick calls. */
@Mixin(Level.class)
public abstract class LevelRandValueAccess implements ChunkTick.RandValue {
    @Shadow
    protected int randValue;

    @Override
    public int am$randValue() {
        return this.randValue;
    }

    @Override
    public void am$setRandValue(int v) {
        this.randValue = v;
    }
}
