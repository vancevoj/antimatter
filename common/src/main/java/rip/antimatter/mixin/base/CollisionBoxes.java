package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.*;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;

@Mixin(World.class)
abstract class CollisionBoxes {
    @Redirect(method="getCollisionBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/AxisAlignedBB;ZLjava/util/List;)Z",
            at=@At(value="INVOKE",target="Lnet/minecraft/block/state/IBlockState;addCollisionBoxToList(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/util/math/AxisAlignedBB;Ljava/util/List;Lnet/minecraft/entity/Entity;Z)V"),require=0)
    private void am$cube(IBlockState state,World world,BlockPos pos,AxisAlignedBB box,List<AxisAlignedBB> out,Entity entity,boolean actual) {
        if (entity==null ? Feature.PARTICLE_COLLIDE.on() : Feature.SIM_COLLIDE.on()) {
            Block b=state.getBlock();
            if (b==Blocks.AIR) return;
            if (b==Blocks.STONE || b==Blocks.BEDROCK || b==Blocks.DIRT || b==Blocks.GRASS || b==Blocks.COBBLESTONE
                    || b==Blocks.PLANKS || b==Blocks.SAND || b==Blocks.GRAVEL || b==Blocks.NETHERRACK || b==Blocks.END_STONE) {
                int x=pos.getX(),y=pos.getY(),z=pos.getZ();
                if (box.maxX>x && box.minX<x+1 && box.maxY>y && box.minY<y+1 && box.maxZ>z && box.minZ<z+1)
                    out.add(new AxisAlignedBB(x,y,z,x+1,y+1,z+1));
                return;
            }
        }
        state.addCollisionBoxToList(world,pos,box,out,entity,actual);
    }
}
