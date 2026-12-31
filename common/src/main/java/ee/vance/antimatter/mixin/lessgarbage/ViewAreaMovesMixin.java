package ee.vance.antimatter.mixin.lessgarbage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.frame.ViewMoves;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** frame.lessGarbage: the camera move re-places only the columns it changes (see {@link ViewMoves}). */
@Mixin(ViewArea.class)
public abstract class ViewAreaMovesMixin implements ViewMoves.Grid {
    @Shadow
    @Final
    protected Level level;
    @Shadow
    protected int sectionGridSizeY;
    @Shadow
    protected int sectionGridSizeX;
    @Shadow
    protected int sectionGridSizeZ;
    @Shadow
    public SectionRenderDispatcher.RenderSection[] sections;

    @Shadow
    private int getSectionIndex(int x, int y, int z) {
        throw new AssertionError();
    }

    /** The state every section was left in by the last visit (null: unknown). */
    @Unique
    private SectionRenderDispatcher.RenderSection[] antimatter$placed;
    @Unique
    private int antimatter$i;
    @Unique
    private int antimatter$j;
    @Unique
    private int antimatter$gx;
    @Unique
    private int antimatter$gy;
    @Unique
    private int antimatter$gz;
    @Unique
    private int antimatter$minY;
    @Unique
    private long antimatter$moves;

    @WrapMethod(method = "repositionCamera")
    private void antimatter$reposition(double viewEntityX, double viewEntityZ, Operation<Void> original) {
        SectionRenderDispatcher.RenderSection[] secs = this.sections;
        boolean known = this.antimatter$placed != null && this.antimatter$placed == secs;
        this.antimatter$placed = null;
        if (!ViewMoves.usable()) {
            original.call(viewEntityX, viewEntityZ);
            return;
        }
        int i = Mth.ceil(viewEntityX);
        int j = Mth.ceil(viewEntityZ);
        int minY = this.level.getMinBuildHeight();
        int gx = this.sectionGridSizeX;
        int gy = this.sectionGridSizeY;
        int gz = this.sectionGridSizeZ;
        if (known && this.antimatter$moves == ViewMoves.moves && gx == this.antimatter$gx && gy == this.antimatter$gy
                && gz == this.antimatter$gz && minY == this.antimatter$minY) {
            try {
                ViewMoves.move(this, gx, gy, gz, minY, this.antimatter$i, this.antimatter$j, i, j);
            } catch (Throwable t) {
                Guard.fail(Feature.FRAME_GARBAGE, t);
                original.call(viewEntityX, viewEntityZ);
            }
        } else {
            original.call(viewEntityX, viewEntityZ);
        }
        // every section now sits at the place this camera column gives it
        this.antimatter$i = i;
        this.antimatter$j = j;
        this.antimatter$gx = gx;
        this.antimatter$gy = gy;
        this.antimatter$gz = gz;
        this.antimatter$minY = minY;
        this.antimatter$moves = ViewMoves.moves;
        this.antimatter$placed = secs == this.sections ? secs : null;
    }

    @Override
    public int antimatter$index(int x, int y, int z) {
        return this.getSectionIndex(x, y, z);
    }

    @Override
    public void antimatter$place(int index, int x, int y, int z) {
        SectionRenderDispatcher.RenderSection s = this.sections[index];
        BlockPos o = s.getOrigin();
        if (x != o.getX() || y != o.getY() || z != o.getZ()) {
            s.setOrigin(x, y, z);
        }
    }
}
