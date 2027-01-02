package rip.antimatter.mixin.terrain;

import rip.antimatter.terrain.Land;
import rip.antimatter.mesher.Builds;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.WorldRenderer;
import rip.antimatter.core.Feature;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.client.renderer.culling.ICamera;
import java.util.ArrayList;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @Shadow private WorldRenderer[] worldRenderers;
    @Shadow private int glRenderListBase;
    @Shadow private int renderChunksWide, renderChunksDeep, renderChunksTall;
    @Shadow private WorldRenderer[] sortedWorldRenderers;
    @Shadow private int renderSortedRenderers(int start, int end, int pass, double t) { throw new AssertionError(); }
    @Unique private boolean am$first;
    @Unique private ArrayList<WorldRenderer> am$near;
    @Unique private WorldRenderer[] am$water;
    @Unique private int am$version = -1, am$count;
    @Unique private ICamera am$view;

    @Inject(method = "clipRenderersByFrustum", at = @At("HEAD"))
    private void am$camera(ICamera camera, float partial, CallbackInfo ci) { am$view = camera; }

    @Inject(method = "markRenderersForNewPosition", at = @At("HEAD"))
    private void am$invalidate(CallbackInfo ci) { am$version = -1; }

    /** The second pass only needs sections with glass or water, still in the game's order. */
    @Redirect(method = "sortAndRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderGlobal;renderSortedRenderers(IIID)I"))
    private int am$layer(RenderGlobal renderer, int start, int end, int pass, double t) {
        WorldRenderer[] order = sortedWorldRenderers;
        if (pass != 1 || !Land.enabled() || !Feature.SECTION_LISTS.on() || start != 0 || end != order.length)
            return renderSortedRenderers(start, end, pass, t);
        if (am$water == null || am$water.length != end) {
            am$water = new WorldRenderer[end];
            am$version = -1;
        }
        if (am$version != Land.revision) {
            am$count = 0;
            // Pass one walks backwards from array.length, even for a partial range.
            for (int i=end-1; i>=0; i--) {
                WorldRenderer w=order[i];
                if (w != null && Land.translucent(w)) am$water[end-(++am$count)] = w;
            }
            am$version = Land.revision;
        }
        try {
            sortedWorldRenderers = am$water;
            return renderSortedRenderers(0, am$count, pass, t);
        } finally {
            sortedWorldRenderers = order;
        }
    }

    /** The client already discards this list at the end of each rebuild sweep. */
    @Redirect(method = "updateRenderers", at = @At(value = "NEW", target = "java/util/ArrayList", remap = false), require = 0)
    private ArrayList<WorldRenderer> am$scratch() {
        if (!Feature.GARBAGE.on()) return new ArrayList<>();
        if (am$near == null) am$near = new ArrayList<>(16);
        else am$near.clear();
        return am$near;
    }

    @Inject(method = "updateRenderers", at = @At("HEAD"))
    private void am$priorities(EntityLivingBase eye, boolean visible, CallbackInfoReturnable<Boolean> ci) {
        if (eye == null || !Land.enabled()) return;
        boolean first = am$first && Feature.JOIN_FIRST_VIEW.on();
        boolean order = Feature.BUILD_ORDER.on();
        if ((!first && !order) || worldRenderersToUpdate.isEmpty()) return;
        WorldRenderer nearest = null;
        double score = Double.POSITIVE_INFINITY;
        int x = (int)Math.floor(eye.posX) >> 4, y = (int)Math.floor(eye.posY) >> 4, z = (int)Math.floor(eye.posZ) >> 4;
        for (int i = 0; i < worldRenderersToUpdate.size(); i++) {
            WorldRenderer w = worldRenderersToUpdate.get(i);
            if (w == null || !w.needsUpdate) continue;
            if (first && w.posX >> 4 == x && w.posY >> 4 == y && w.posZ >> 4 == z) {
                if (w.worldObj.blockExists(w.posX, w.posY, w.posZ)) {
                    am$first = false;
                    nearest = w;
                    break;
                }
                continue;
            }
            if (!order || !w.isInFrustum) continue;
            double d = w.distanceToEntitySquared(eye);
            if (d < score) { score = d; nearest = w; }
        }
        if (nearest != null && worldRenderersToUpdate.remove(nearest)) nearest.updateRenderer(eye);
    }

    @Redirect(method = "updateRenderers", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/WorldRenderer;updateRenderer(Lnet/minecraft/entity/EntityLivingBase;)V"))
    private void am$refresh(WorldRenderer section, EntityLivingBase eye) {
        section.updateRenderer(eye);
        if (Feature.WHOLE_VIEW.on() && am$view != null && !section.skipAllRenderPasses())
            section.updateInFrustum(am$view);
    }

    @Inject(method = "markBlocksForUpdate", at = @At("HEAD"), cancellable = true)
    private void am$range(int x1,int y1,int z1,int x2,int y2,int z2,CallbackInfo ci) {
        if (!Feature.DIRTY_MESH.on() || worldRenderers == null || renderChunksWide <= 0 || renderChunksDeep <= 0) return;
        int ax=x1>>4, bx=x2>>4, az=z1>>4, bz=z2>>4;
        int ay=Math.max(0,y1>>4), by=Math.min(renderChunksTall-1,y2>>4);
        if (bx-ax>=renderChunksWide || bz-az>=renderChunksDeep) {
            for (WorldRenderer w:worldRenderers) {
                if (w==null || w.needsUpdate) continue;
                int x=w.posX>>4, y=w.posY>>4, z=w.posZ>>4;
                if (x>=ax && x<=bx && y>=ay && y<=by && z>=az && z<=bz) am$dirty(w);
            }
        } else {
            for (int z=az;z<=bz;z++) for (int y=ay;y<=by;y++) for (int x=ax;x<=bx;x++) {
                int row=Math.floorMod(z,renderChunksDeep)*renderChunksTall+y;
                WorldRenderer w=worldRenderers[row*renderChunksWide+Math.floorMod(x,renderChunksWide)];
                if (w!=null && !w.needsUpdate && w.posX>>4==x && w.posY>>4==y && w.posZ>>4==z) am$dirty(w);
            }
        }
        ci.cancel();
    }

    @Unique private void am$dirty(WorldRenderer w) {
        w.markDirty();
        worldRenderersToUpdate.add(w);
    }
    @Shadow private java.util.List<WorldRenderer> worldRenderersToUpdate;
    @Inject(method = "clipRenderersByFrustum", at = @At("RETURN"))
    private void am$visible(CallbackInfo ci) {
        rip.antimatter.terrain.Ahead.update(worldRenderers, worldRenderersToUpdate);
    }
    @Inject(method = "renderSortedRenderers", at = @At("HEAD"), cancellable = true)
    private void am$restore(int start, int end, int pass, double t,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> ci) {
        if (Land.before(start,end,pass,t)) ci.setReturnValue(0);
    }
    @Inject(method = "renderSortedRenderers", at = @At("RETURN"))
    private void am$save(int start, int end, int pass, double t,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> ci) {
        Land.after(pass);
    }

    @Inject(method = "clipRenderersByFrustum", at = @At("HEAD"))
    private void am$publish(CallbackInfo ci) { Builds.publish(); }

    @Inject(method = "loadRenderers", at = @At("RETURN"))
    private void am$size(CallbackInfo ci) {
        am$version = -1;
        am$water = null;
        am$near = null;
        am$first = true;
        am$view = null;
        Land.reset(glRenderListBase, worldRenderers);
    }

    @Inject(method = "setWorldAndLoadRenderers", at = @At("HEAD"))
    private void am$clear(WorldClient world, CallbackInfo ci) { am$water=null; am$near=null; am$view=null; Land.reset(0, null); }
}
