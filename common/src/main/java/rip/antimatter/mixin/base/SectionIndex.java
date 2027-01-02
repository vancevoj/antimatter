package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.util.ClassInheritanceMultiMap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.sim.Entities;
import java.util.*;
import net.minecraft.entity.Entity;

@Mixin(ClassInheritanceMultiMap.class)
abstract class SectionIndex implements Entities {
    @Shadow @Final private List<Entity> values;
    @Shadow @Final private Map<Class<?>,List<Entity>> map;
    @Shadow protected abstract Class<?> initializeClassLookup(Class<?> type);
    @Unique private boolean am$inventory;
    @Unique private Class<?> am$key;
    @Unique private List<Entity> am$list;

    @Override public List<Entity> am$all() { return values; }
    @Override public boolean am$noInventory() { return !am$inventory; }
    @Override public List<Entity> am$type(Class<?> type) {
        if (Feature.SIM_SECTION_INDEX.on() && am$key==type && am$list!=null) return am$list;
        List<Entity> found=map.get(initializeClassLookup(type));
        am$key=type;
        am$list=found;
        return found;
    }

    @Inject(method="add",at=@At("HEAD"))
    private void am$track(Object value,CallbackInfoReturnable<Boolean> ci) {
        am$key=null; am$list=null;
        if (value instanceof net.minecraft.inventory.IInventory || value instanceof net.minecraft.entity.IEntityMultiPart
                || value instanceof Entity && ((Entity)value).getParts()!=null) am$inventory=true;
    }

    @Inject(method="remove",at=@At("RETURN"))
    private void am$invalidate(Object value,CallbackInfoReturnable<Boolean> ci) {
        if (values.isEmpty()) am$inventory=false;
        am$key=null; am$list=null;
    }
}
