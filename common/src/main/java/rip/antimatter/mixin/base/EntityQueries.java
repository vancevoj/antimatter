package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.sim.Entities;
import java.util.List;
import net.minecraft.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.command.IEntitySelector;

@Mixin(Chunk.class)
@SuppressWarnings("unchecked")
abstract class EntityQueries {
    @Inject(method="<init>(Lnet/minecraft/world/World;II)V",at=@At("RETURN"))
    private void am$index(CallbackInfo ci) {
        if (!Feature.SIM_ENTITY_QUERY.on() || (!Feature.SIM_SECTION_INDEX.on() && !Feature.SIM_HOPPER.on())) return;
        List<Entity>[] lists=((Chunk)(Object)this).entityLists;
        for (int i=0;i<lists.length;i++)
            if (lists[i].getClass()==java.util.ArrayList.class && lists[i].isEmpty()) lists[i]=new Entities();
    }

    @Inject(method="getEntitiesWithinAABBForEntity",at=@At("HEAD"),cancellable=true)
    private void am$near(Entity exclude,AxisAlignedBB box,List<Entity> output,IEntitySelector match,CallbackInfo ci) {
        if (!Feature.SIM_ENTITY_QUERY.on()) return;
        List<Entity>[] sections=((Chunk)(Object)this).entityLists;
        double radius=Entities.Radius.get();
        int end=MathHelper.clamp_int(MathHelper.floor_double((box.maxY+radius)/16),0,sections.length-1);
        boolean inventory=Feature.SIM_HOPPER.on() && (Object)match==IEntitySelector.selectInventories;
        for (int i=MathHelper.clamp_int(MathHelper.floor_double((box.minY-radius)/16),0,sections.length-1);i<=end;i++) {
            List<Entity> list=sections[i];
            if (inventory && list instanceof Entities && ((Entities)list).noInventory()) continue;
            for(int j=0;j<list.size();j++) {
                Entity e=list.get(j);
                if (e==exclude || !e.boundingBox.intersectsWith(box)) continue;
                if (match!=null && !match.isEntityApplicable(e)) continue;
                output.add(e);
                Entity[] parts=e.getParts();
                if (parts!=null) for(Entity part:parts)
                    if (part!=exclude && part.boundingBox.intersectsWith(box) && (match==null || match.isEntityApplicable(part))) output.add(part);
            }
        }
        ci.cancel();
    }

    @Inject(method="getEntitiesOfTypeWithinAAAB",at=@At("HEAD"),cancellable=true)
    private void am$type(Class<?> type,AxisAlignedBB box,List<Entity> output,IEntitySelector match,CallbackInfo ci) {
        if (!Feature.SIM_ENTITY_QUERY.on()) return;
        List<Entity>[] sections=((Chunk)(Object)this).entityLists;
        double radius=Entities.Radius.get();
        int end=MathHelper.clamp_int(MathHelper.floor_double((box.maxY+radius)/16),0,sections.length-1);
        for (int i=MathHelper.clamp_int(MathHelper.floor_double((box.minY-radius)/16),0,sections.length-1);i<=end;i++) {
            List<Entity> list=sections[i];
            if (list.isEmpty()) continue;
            if (match==null && list instanceof Entities && Feature.SIM_SECTION_INDEX.on())
                list=((Entities)list).ofType(type);
            for(int j=0;j<list.size();j++) {
                Entity e=list.get(j);
                if (type.isInstance(e) && e.boundingBox.intersectsWith(box) && (match==null || match.isEntityApplicable(e))) output.add(e);
            }
        }
        ci.cancel();
    }
}
