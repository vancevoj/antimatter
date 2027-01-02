package rip.antimatter.mixin.terrain;

import rip.antimatter.terrain.Land;
import rip.antimatter.terrain.WaterCache;
import rip.antimatter.mesher.Builds;
import rip.antimatter.mesher.CubeMesh;
import rip.antimatter.terrain.SectionHooks;
import rip.antimatter.terrain.SectionGraph;
import net.minecraft.block.Block;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.World;
import net.minecraft.world.IBlockAccess;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.shader.TesselatorVertexState;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leave building, tile registration and the transparent vertex state in the game's hands. */
@Mixin(WorldRenderer.class)
abstract class SectionMixin implements Builds.Target {
    @Shadow private boolean isInitialized;
    @Shadow private int glRenderList, bytesDrawn;
    @Shadow private TesselatorVertexState vertexState;
    @Shadow public boolean[] skipRenderPass;

    @Inject(method = "setDontDraw", at = @At("HEAD"))
    private void am$discard(CallbackInfo ci) {
        WorldRenderer w = (WorldRenderer)(Object)this;
        Builds.invalidate(w);
        SectionGraph.moved(w.chunkIndex);
        Land.moved(w);
        Land.discard(glRenderList);
        Land.discard(glRenderList + 1);
    }

    @Override public void am$install(CubeMesh mesh, boolean lit) {
        WorldRenderer w = (WorldRenderer)(Object)this;
        Land.install(w, glRenderList, mesh);
        skipRenderPass[0] = mesh.words == 0;
        skipRenderPass[1] = true;
        vertexState = null;
        bytesDrawn = mesh.words / 7 * 32;
        w.isChunkLit = lit;
        isInitialized = true;
        Land.layers(w);
        WorldRenderer.chunksUpdated++;
    }

    @Inject(method = "updateRenderer", at = @At("HEAD"), cancellable = true)
    private void am$startBuild(EntityLivingBase entity, CallbackInfo ci) {
        WorldRenderer w = (WorldRenderer)(Object)this;
        if (w.needsUpdate) rip.antimatter.mesher.Detail.begin(w, entity);
        if (Builds.offer(w, entity)) {
            w.needsUpdate = false;
            ci.cancel();
            return;
        }
        SectionGraph.begin(w);
    }

    @Redirect(method = "updateRenderer", require = 0,
            at = @At(value = "NEW", target = "net/minecraft/world/ChunkCache"))
    private ChunkCache am$border(World world, int x, int y, int z, int x1, int y1, int z1, int pad) {
        return WaterCache.forSection(world, x, y, z, x1, y1, z1, pad);
    }

    @Group(name = "am$blocks", min = 1, max = 1)
    @Redirect(method = "updateRenderer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/IBlockAccess;getBlock(III)Lnet/minecraft/block/Block;"))
    private Block am$read(IBlockAccess cache, int x, int y, int z) {
        Block block = cache.getBlock(x, y, z);
        SectionGraph.block(block, x, y, z);
        return rip.antimatter.mesher.Detail.choose(block);
    }

    @Group(name = "am$blocks", min = 1, max = 1)
    @Redirect(method = "updateRenderer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/ChunkCache;getBlock(III)Lnet/minecraft/block/Block;"))
    private Block am$readForge(ChunkCache cache, int x, int y, int z) {
        Block block = cache.getBlock(x, y, z);
        SectionGraph.block(block, x, y, z);
        return rip.antimatter.mesher.Detail.choose(block);
    }

    @Inject(method = "updateRenderer", at = @At("RETURN"))
    private void am$empty(EntityLivingBase entity, CallbackInfo ci) {
        SectionGraph.finish();
        Land.layers((WorldRenderer)(Object)this);
        Builds.end((WorldRenderer)(Object)this);
        if (skipRenderPass[0]) Land.discard(glRenderList);
        if (skipRenderPass[1]) Land.discard(glRenderList + 1);
    }

    @Inject(method = "preRenderBlocks", at = @At("HEAD"), cancellable = true)
    private void am$begin(int pass, CallbackInfo ci) {
        WorldRenderer w = (WorldRenderer)(Object)this;
        if (!Land.begin(w, glRenderList + pass)) return;
        SectionHooks.before(w, pass);
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.setTranslation(-w.posX, -w.posY, -w.posZ);
        ci.cancel();
    }

    @Inject(method = "postRenderBlocks", at = @At("HEAD"), cancellable = true)
    private void am$finish(int pass, EntityLivingBase entity, CallbackInfo ci) {
        if (!Land.active()) return;
        Tessellator tessellator = Tessellator.instance;
        if (pass == 1 && !skipRenderPass[pass])
            vertexState = tessellator.getVertexState((float)entity.posX, (float)entity.posY, (float)entity.posZ);
        bytesDrawn += tessellator.draw();
        SectionHooks.after((WorldRenderer)(Object)this, pass);
        tessellator.setTranslation(0, 0, 0);
        Land.finish(pass);
        ci.cancel();
    }
}
