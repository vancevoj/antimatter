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
import net.minecraft.init.Blocks;

@Mixin(World.class)
abstract class CollisionBoxes {
    @Redirect(method={"getCollidingBoundingBoxes", "func_147461_a"}, at = @At(value="INVOKE",
            target="Lnet/minecraft/block/Block;addCollisionBoxesToList(Lnet/minecraft/world/World;IIILnet/minecraft/util/AxisAlignedBB;Ljava/util/List;Lnet/minecraft/entity/Entity;)V"), require=0)
    private void am$cube(Block b, World world, int x,int y,int z, AxisAlignedBB box, List<AxisAlignedBB> out, Entity entity) {
        if (entity instanceof net.minecraft.client.particle.EntityFX ? Feature.PARTICLE_COLLIDE.on() : Feature.SIM_COLLIDE.on()) {
            if (b==Blocks.air) return;
            if (b==Blocks.stone || b==Blocks.bedrock || b==Blocks.dirt || b==Blocks.grass || b==Blocks.cobblestone
                    || b==Blocks.planks || b==Blocks.sand || b==Blocks.gravel || b==Blocks.netherrack || b==Blocks.end_stone) {
                if (box.maxX>x && box.minX<x+1 && box.maxY>y && box.minY<y+1 && box.maxZ>z && box.minZ<z+1)
                    out.add(AxisAlignedBB.getBoundingBox(x,y,z,x+1,y+1,z+1));
                return;
            }
        }
        b.addCollisionBoxesToList(world,x,y,z,box,out,entity);
    }
}
