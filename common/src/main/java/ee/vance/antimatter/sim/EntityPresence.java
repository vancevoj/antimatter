package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Log;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTypeTest;

import java.util.IdentityHashMap;
import java.util.Set;

/**
 * One word per class for the lifetime of a world's section storage. Each bit means an instance of
 * this class or a subclass has entered an 8x8 chunk area. Distant areas alias, and bits never clear.
 * A missed opportunity costs the normal search. An empty mask intersection rules out the whole walk,
 * including Minecraft's per-section construction and maintenance of empty lists for that class.
 */
public final class EntityPresence {
    public interface Member {
        void antimatter$observe(EntityPresence owner, long bit);
    }

    private final Thread owner = Thread.currentThread();
    private final IdentityHashMap<Class<?>, Seen> types = new IdentityHashMap<>();
    private final Class<?> byClass, byExact;
    private volatile boolean unsafe;
    static long skipped;

    private static final class Seen {
        long areas;
    }

    private EntityPresence(Class<?> byClass, Class<?> byExact) {
        this.byClass = byClass;
        this.byExact = byExact;
    }

    static EntityPresence create(Class<?> base) {
        if (base != Entity.class) return null;
        try {
            Class<?> normal = EntityTypeTest.forClass(Entity.class).getClass();
            Class<?> exact = EntityTypeTest.forExactClass(Entity.class).getClass();
            if (!normal.isAnonymousClass() || !exact.isAnonymousClass()
                    || normal.getEnclosingClass() != EntityTypeTest.class || exact.getEnclosingClass() != EntityTypeTest.class
                    || ForeignMixins.touching(EntityTypeTest.class.getName(), Set.of()) != null
                    || ForeignMixins.touching(normal.getName(), Set.of()) != null
                    || ForeignMixins.touching(exact.getName(), Set.of()) != null
                    || ForeignMixins.touching(EntitySection.class.getName(), Set.of("<init>", "add", "isEmpty", "getStatus")) != null
                    || ForeignMixins.exposing(EntitySectionStorage.class.getName(), Set.of("sections")) != null
                    || ForeignMixins.exposing(EntitySection.class.getName(), Set.of("storage")) != null
                    || ForeignMixins.exposing(ClassInstanceMultiMap.class.getName(), Set.of("allInstances", "byClass")) != null) {
                return null;
            }
            return new EntityPresence(normal, exact);
        } catch (Throwable t) {
            Log.warn("Entity class tracking unavailable: " + t.getClass().getSimpleName());
            return null;
        }
    }

    public void attach(long sectionId, EntitySection<?> section) {
        if (unsafe) return;
        if (owner != Thread.currentThread() || section == null || section.getClass() != EntitySection.class
                || !(section instanceof Member member) || !section.isEmpty()) {
            unsafe = true;
            return;
        }
        member.antimatter$observe(this, area(SectionPos.x(sectionId) >> 3, SectionPos.z(sectionId) >> 3));
    }

    private static long area(int x, int z) {
        return 1L << ((x & 7) | ((z & 7) << 3));
    }

    /** Called before an addition, including moves between sections. Failed adds only overestimate presence. */
    public void adding(Object entity, long bit) {
        if (unsafe) return;
        if (owner != Thread.currentThread() || !(entity instanceof Entity)) {
            unsafe = true;
            return;
        }
        for (Class<?> type = entity.getClass(); type != Entity.class; type = type.getSuperclass()) {
            Seen seen = types.get(type);
            if (seen == null) {
                if (types.size() >= 4096) {
                    unsafe = true;
                    return;
                }
                types.put(type, seen = new Seen());
            } else if ((seen.areas & bit) != 0) {
                // This bit was propagated up the full superclass chain on first observation.
                return;
            }
            seen.areas |= bit;
        }
    }

    /** Uses the section walk's padded limits. No assumption about bounding boxes or visibility. */
    boolean absent(EntityTypeTest<?, ?> test, int x0, int z0, int x1, int z1) {
        if (unsafe || test == null || (test.getClass() != byClass && test.getClass() != byExact)) return false;
        Class<?> type = test.getBaseClass();
        if (type == null || type == Entity.class || !Entity.class.isAssignableFrom(type)) return false;
        Seen seen = types.get(type);
        if (seen != null) {
            int left = x0 >> 3, right = x1 >> 3, back = z0 >> 3, front = z1 >> 3;
            // Up to four cells. Larger boxes fall through rather than scanning the coverage mask.
            if (left > right || back > front || right - left > 1 || front - back > 1) return false;
            long mask = area(left, back) | area(right, back) | area(left, front) | area(right, front);
            if ((seen.areas & mask) != 0) return false;
        }
        if (ee.vance.antimatter.probe.Watch.on()) skipped++;
        return true;
    }
}
