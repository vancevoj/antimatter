package ee.vance.antimatter.mixin.lessgarbage;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.RotatingSectionStorage;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The eye enters another section: only the columns of the grid that get another place are visited, in the game's order.
 * The game asks every section of the grid (57,000 at 24 chunks, in two grids) whether it is still in its place.
 */
@Mixin(RotatingSectionStorage.class)
public abstract class GridMoveMixin {
    @Shadow @Final private int radius;
    @Shadow @Final private int minY;
    @Shadow @Final private int maxY;
    @Shadow @Final private int sectionGridSizeXZ;
    @Shadow private SectionPos centerSectionPos;

    @Shadow
    public abstract RotatingSectionStorage.Value getValue(int x, int y, int z);

    @Inject(method = "repositionCenter", at = @At("HEAD"), cancellable = true)
    private void antimatter$columns(SectionPos to, CallbackInfoReturnable<Boolean> ci) {
        SectionPos from = centerSectionPos;
        if (from.x() == Integer.MIN_VALUE || to.equals(from) || !Feature.FRAME_GARBAGE.on()) return; // the first placement is the game's
        int size = sectionGridSizeXZ, x0 = from.x() - radius, z0 = from.z() - radius, x1 = to.x() - radius, z1 = to.z() - radius;
        if (x0 != x1 || z0 != z1) {
            for (int gx = 0; gx < size; gx++) {
                int ox = x0 + Math.floorMod(gx - x0, size), nx = x1 + Math.floorMod(gx - x1, size);
                for (int gz = 0; gz < size; gz++) {
                    int oz = z0 + Math.floorMod(gz - z0, size), nz = z1 + Math.floorMod(gz - z1, size);
                    if (ox == nx && oz == nz) continue;
                    for (int y = minY; y <= maxY; y++) {
                        RotatingSectionStorage.Value v = getValue(ox, y, oz);
                        long node = SectionPos.asLong(nx, y, nz);
                        if (v.getSectionNode() != node) v.setSectionNode(node);
                    }
                }
            }
        }
        centerSectionPos = to;
        ci.setReturnValue(true);
    }
}
