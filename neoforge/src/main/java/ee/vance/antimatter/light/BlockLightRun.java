package ee.vance.antimatter.light;

import ee.vance.antimatter.mixin.lightengine.EngineAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LightEngine.QueueEntry;

/**
 * Block light (light.engine.block): vanilla's BlockLightEngine rules, step by step and in vanilla's order (node checks
 * in the set's order, then every decrease, then every increase, through vanilla's own queues), on the run's section
 * table instead of map lookups. Every value read and written, every block state, opacity, emission and shape check and
 * every queue entry is the one vanilla makes, so the light is the same byte for byte (LightProof).
 */
final class BlockLightRun extends LightRun {
    private static final long PULL_LIGHT_IN_ENTRY = QueueEntry.decreaseAllDirections(1);

    BlockLightRun(EngineAccess engine) {
        super(engine);
    }

    @Override
    public boolean active() {
        return LightEngines.blockActive();
    }

    @Override
    public void fail(Throwable t) {
        LightEngines.fail(ee.vance.antimatter.core.Feature.LIGHT_ENGINE_BLOCK, t);
    }

    /** Vanilla's getEmission: the block's (position-aware) emission, zero where light is off in the column. */
    private int emission(int s, BlockState state, int x, int y, int z) {
        int e = state.getLightEmission(this.level, this.pos.set(x, y, z));
        return e > 0 && this.lightOn[s] ? e : 0;
    }

    @Override
    void checkNode(long p) {
        int x = BlockPos.getX(p);
        int y = BlockPos.getY(p);
        int z = BlockPos.getZ(p);
        int s = this.slotOf(x, y, z);
        if (this.layer[s] == null) {
            return;
        }
        BlockState state = this.state(s, x, y, z);
        int emission = this.emission(s, state, x, y, z);
        int stored = this.get(s, x, y, z);
        if (emission < stored) {
            this.set(s, x, y, z, 0);
            this.enqueueDecrease(p, QueueEntry.decreaseAllDirections(stored));
        } else {
            this.enqueueDecrease(p, PULL_LIGHT_IN_ENTRY);
        }
        if (emission > 0) {
            this.enqueueIncrease(p, QueueEntry.increaseLightFromEmission(emission, emptyShape(state)));
        }
    }

    @Override
    void propagateIncrease(long p, int x, int y, int z, long entry, int level) {
        BlockState from = null;
        for (Direction dir : DIRS) {
            if (!QueueEntry.shouldPropagateInDirection(entry, dir)) {
                continue;
            }
            int nx = x + dir.getStepX();
            int ny = y + dir.getStepY();
            int nz = z + dir.getStepZ();
            int s = this.slotOf(nx, ny, nz);
            if (this.layer[s] == null) {
                continue;
            }
            int stored = this.get(s, nx, ny, nz);
            if (level - 1 <= stored) {
                continue;
            }
            BlockState to = this.state(s, nx, ny, nz);
            int l = level - this.opacity(to, nx, ny, nz);
            if (l <= stored) {
                continue;
            }
            if (from == null) {
                from = QueueEntry.isFromEmptyShape(entry) ? AIR : this.state(this.slotOf(x, y, z), x, y, z);
            }
            long n = BlockPos.asLong(nx, ny, nz);
            if (!this.occludes(p, from, n, to, dir)) {
                this.set(s, nx, ny, nz, l);
                if (l > 1) {
                    this.enqueueIncrease(n, QueueEntry.increaseSkipOneDirection(l, emptyShape(to), dir.getOpposite()));
                }
            }
        }
    }

    @Override
    void propagateDecrease(long p, long entry) {
        int x = BlockPos.getX(p);
        int y = BlockPos.getY(p);
        int z = BlockPos.getZ(p);
        int level = QueueEntry.getFromLevel(entry);
        for (Direction dir : DIRS) {
            if (!QueueEntry.shouldPropagateInDirection(entry, dir)) {
                continue;
            }
            int nx = x + dir.getStepX();
            int ny = y + dir.getStepY();
            int nz = z + dir.getStepZ();
            int s = this.slotOf(nx, ny, nz);
            if (this.layer[s] == null) {
                continue;
            }
            int stored = this.get(s, nx, ny, nz);
            if (stored == 0) {
                continue;
            }
            long n = BlockPos.asLong(nx, ny, nz);
            if (stored <= level - 1) {
                BlockState state = this.state(s, nx, ny, nz);
                int emission = this.emission(s, state, nx, ny, nz);
                this.set(s, nx, ny, nz, 0);
                if (emission < stored) {
                    this.enqueueDecrease(n, QueueEntry.decreaseSkipOneDirection(stored, dir.getOpposite()));
                }
                if (emission > 0) {
                    this.enqueueIncrease(n, QueueEntry.increaseLightFromEmission(emission, emptyShape(state)));
                }
            } else {
                this.enqueueIncrease(n, QueueEntry.increaseOnlyOneDirection(stored, false, dir.getOpposite()));
            }
        }
    }
}
