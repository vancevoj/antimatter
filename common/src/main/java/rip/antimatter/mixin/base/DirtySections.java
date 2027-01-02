package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.ViewFrustum;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.util.math.BlockPos;

@Mixin(ViewFrustum.class)
abstract class DirtySections {
    @Inject(method="markBlocksForUpdate",at=@At("HEAD"),cancellable=true)
    private void am$range(int x1,int y1,int z1,int x2,int y2,int z2,boolean now,CallbackInfo ci) {
        if (!Feature.DIRTY_MESH.on()) return;
        ViewFrustum grid=(ViewFrustum)(Object)this;
        int x0=x1>>4, z0=z1>>4, xx=x2>>4, zz=z2>>4;
        int y0=Math.max(0,y1>>4), yy=Math.min(grid.countChunksY-1,y2>>4);
        if (xx-x0>=grid.countChunksX || zz-z0>=grid.countChunksZ) {
            for (RenderChunk section:grid.renderChunks) {
                BlockPos p=section.getPosition();
                int x=p.getX()>>4,y=p.getY()>>4,z=p.getZ()>>4;
                if (x>=x0 && x<=xx && y>=y0 && y<=yy && z>=z0 && z<=zz) am$dirty(section,now);
            }
        } else {
            for (int x=x0; x<=xx; x++) for (int y=y0; y<=yy; y++) for (int z=z0;z<=zz;z++) {
                int i=(Math.floorMod(z,grid.countChunksZ)*grid.countChunksY+y)*grid.countChunksX+Math.floorMod(x,grid.countChunksX);
                RenderChunk section=grid.renderChunks[i];
                BlockPos p=section.getPosition();
                if (p.getX()>>4==x && p.getY()>>4==y && p.getZ()>>4==z) am$dirty(section,now);
            }
        }
        ci.cancel();
    }

    @Unique private static void am$dirty(RenderChunk section,boolean now) {
        if (!section.needsUpdate() || now && !section.needsImmediateUpdate()) section.setNeedsUpdate(now);
    }
}
