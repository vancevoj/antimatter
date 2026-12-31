package ee.vance.antimatter.mixin.simquery;

import net.minecraft.util.ClassInstanceMultiMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

/** Read access to the lists behind an entity section (sim.entityQuery). */
@Mixin(ClassInstanceMultiMap.class)
public interface ClassInstanceMultiMapAccess<T> {
    @Accessor("allInstances")
    List<T> am$allInstances();

    @Accessor("byClass")
    Map<Class<?>, List<T>> am$byClass();
}
