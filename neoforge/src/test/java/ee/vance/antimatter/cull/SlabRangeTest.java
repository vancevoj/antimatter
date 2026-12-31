package ee.vance.antimatter.cull;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SlabRangeTest {
    abstract static class Plain implements BlockEntityRenderer<BlockEntity> {
    }

    abstract static class Extended extends Plain {
        @Override public int getViewDistance() {
            return 512;
        }
    }

    abstract static class Inherited extends Extended {
    }

    abstract static class Custom implements BlockEntityRenderer<ChestBlockEntity> {
        @Override public boolean shouldRender(ChestBlockEntity chest, Vec3 position) {
            return true;
        }
    }

    @Test
    void onlyUnmodifiedDispatcherDistanceQualifies() {
        assertTrue(EntityCull.standardRange(Plain.class));
        assertFalse(EntityCull.standardRange(Extended.class));
        assertFalse(EntityCull.standardRange(Inherited.class));
        assertFalse(EntityCull.standardRange(Custom.class));
        assertFalse(EntityCull.standardRange(Object.class));
    }
}
