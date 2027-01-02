package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.*;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;

@Mixin(World.class)
abstract class CollisionBoxes {
    @Redirect(method={"getCollidingBoundingBoxes", "getCollisionBoxes"}, at = @At(value="INVOKE",
            target="Lnet/minecraft/block/Block;addCollisionBoxesToList(Lnet/minecraft/world/World;Lnet/minecraft/util/BlockPos;Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/util/AxisAlignedBB;Ljava/util/List;Lnet/minecraft/entity/Entity;)V"), require=0)
    private void am$cube(Block b, World world, BlockPos pos, IBlockState state, AxisAlignedBB box, List<AxisAlignedBB> out, Entity entity) {
        if (entity instanceof net.minecraft.client.particle.EntityFX ? Feature.PARTICLE_COLLIDE.on() : Feature.SIM_COLLIDE.on()) {
            if (b==Blocks.air) return;
            if (b==Blocks.stone || b==Blocks.bedrock || b==Blocks.dirt || b==Blocks.grass || b==Blocks.cobblestone
                    || b==Blocks.planks || b==Blocks.sand || b==Blocks.gravel || b==Blocks.netherrack || b==Blocks.end_stone) {
                int x=pos.getX(),y=pos.getY(),z=pos.getZ();
                if (box.maxX>x && box.minX<x+1 && box.maxY>y && box.minY<y+1 && box.maxZ>z && box.minZ<z+1)
                    out.add(new AxisAlignedBB(x,y,z,x+1,y+1,z+1));
                return;
            }
        }
        b.addCollisionBoxesToList(world,pos,state,box,out,entity);
    }
}
