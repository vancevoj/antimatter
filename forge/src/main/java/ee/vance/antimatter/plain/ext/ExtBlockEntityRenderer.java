package ee.vance.antimatter.plain.ext;

public interface ExtBlockEntityRenderer {
    default net.minecraft.world.phys.AABB antimatter$getRenderBoundingBox(net.minecraft.world.level.block.entity.BlockEntity entity) { return entity.getRenderBoundingBox(); }
}
