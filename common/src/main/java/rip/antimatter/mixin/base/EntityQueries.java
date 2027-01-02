package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.sim.Entities;
import java.util.List;
import net.minecraft.util.*;
import net.minecraft.util.ClassInheritanceMultiMap;
import net.minecraft.entity.Entity;
import com.google.common.base.Predicate;

@Mixin(Chunk.class)
abstract class EntityQueries {
    @Inject(method="getEntitiesWithinAABBForEntity",at=@At("HEAD"),cancellable=true)
    private void am$near(Entity exclude,AxisAlignedBB box,List<Entity> output,Predicate<? super Entity> match,CallbackInfo ci) {
        if (!Feature.SIM_ENTITY_QUERY.on()) return;
        ClassInheritanceMultiMap<Entity>[] sections=((Chunk)(Object)this).getEntityLists();
        double radius=Entities.Radius.get();
        int end=MathHelper.clamp_int(MathHelper.floor_double((box.maxY+radius)/16),0,sections.length-1);
        boolean inventory=Feature.SIM_HOPPER.on() && (Object)match==net.minecraft.util.EntitySelectors.selectInventories;
        for (int i=MathHelper.clamp_int(MathHelper.floor_double((box.minY-radius)/16),0,sections.length-1);i<=end;i++) {
            Entities section=(Entities)(Object)sections[i];
            if (inventory && section.am$noInventory()) continue;
            List<Entity> list=section.am$all();
            int n=list.size();
            for(int j=0;j<n;j++) {
                Entity e=list.get(j);
                if (e==exclude || !e.getEntityBoundingBox().intersectsWith(box)) continue;
                if (match==null || match.apply(e)) output.add(e);
                Entity[] parts=e.getParts();
                if (parts!=null) for(Entity part:parts)
                    if (part!=exclude && part.getEntityBoundingBox().intersectsWith(box) && (match==null || match.apply(part))) output.add(part);
                if (n!=list.size()) throw new java.util.ConcurrentModificationException();
            }
        }
        ci.cancel();
    }

    @Inject(method="getEntitiesOfTypeWithinAAAB",at=@At("HEAD"),cancellable=true)
    private void am$type(Class<?> type,AxisAlignedBB box,List<Entity> output,Predicate<? super Entity> match,CallbackInfo ci) {
        if (!Feature.SIM_ENTITY_QUERY.on()) return;
        ClassInheritanceMultiMap<Entity>[] sections=((Chunk)(Object)this).getEntityLists();
        double radius=Entities.Radius.get();
        int end=MathHelper.clamp_int(MathHelper.floor_double((box.maxY+radius)/16),0,sections.length-1);
        for (int i=MathHelper.clamp_int(MathHelper.floor_double((box.minY-radius)/16),0,sections.length-1);i<=end;i++) {
            if (Feature.SIM_SECTION_INDEX.on() && sections[i].isEmpty() && Entity.class.isAssignableFrom(type)) continue;
            List<Entity> list=((Entities)(Object)sections[i]).am$type(type);
            if (list==null) continue;
            int n=list.size();
            for(int j=0;j<n;j++) {
                Entity e=list.get(j);
                if (type.isInstance(e) && e.getEntityBoundingBox().intersectsWith(box) && (match==null || match.apply(e))) output.add(e);
                if (n!=list.size()) throw new java.util.ConcurrentModificationException();
            }
        }
        ci.cancel();
    }
}
