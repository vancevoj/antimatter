package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtBlockEntityRenderer {
    default net.minecraft.world.phys.AABB antimatter$getRenderBoundingBox(net.minecraft.world.level.block.entity.BlockEntity entity) { return ee.vance.antimatter.plain.BlockEntityBoxes.of(entity); }
}
