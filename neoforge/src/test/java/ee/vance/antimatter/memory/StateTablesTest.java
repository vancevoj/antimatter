package ee.vance.antimatter.memory;

import com.google.common.collect.Table;
import com.mojang.serialization.MapCodec;
import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The light table answers every get exactly like vanilla's table, and its on-demand table equals vanilla's. */
class StateTablesTest {
    static final class TestState extends StateHolder<String, TestState> {
        TestState(String owner, Reference2ObjectArrayMap<Property<?>, Comparable<?>> values, MapCodec<TestState> codec) {
            super(owner, values, codec);
        }
    }

    @SuppressWarnings("unchecked")
    static Table<Property<?>, Comparable<?>, TestState> vanilla(TestState s) throws Exception {
        Field f = StateHolder.class.getDeclaredField("neighbours");
        f.setAccessible(true);
        return (Table<Property<?>, Comparable<?>, TestState>) f.get(s);
    }

    static void check(Property<?>... props) throws Exception {
        StateDefinition<String, TestState> def = new StateDefinition.Builder<String, TestState>("o").add(props).create(o -> null, TestState::new);
        Map<Map<Property<?>, Comparable<?>>, TestState> possible = new LinkedHashMap<>();
        for (TestState s : def.getPossibleStates()) {
            possible.put(s.getValues(), s);
        }
        List<Object> probes = new ArrayList<>(List.of(Boolean.TRUE, Boolean.FALSE, 0, 1, 2, 3, 7, 99, Direction.UP, Direction.NORTH, "x"));
        for (TestState s : def.getPossibleStates()) {
            Table<Property<?>, Comparable<?>, TestState> light = StateTables.neighbours(s, possible);
            assertNotNull(light, "definition refused");
            Table<Property<?>, Comparable<?>, TestState> van = vanilla(s);
            for (Property<?> p : props) {
                for (Object v : probes) {
                    assertSame(van.get(p, v), light.get(p, v), s + " " + p.getName() + "=" + v);
                }
                for (Object v : p.getPossibleValues()) {
                    assertSame(van.get(p, v), light.get(p, v));
                }
            }
            assertNull(light.get(BooleanProperty.create("nothere"), Boolean.TRUE));
            // on demand: vanilla's own table, same cells, same iteration order
            assertEquals(van, ((StateTables.Light<TestState>) light).full());
            assertEquals(new ArrayList<>(van.rowKeySet()), new ArrayList<>(light.rowKeySet()));
            assertEquals(new ArrayList<>(van.columnKeySet()), new ArrayList<>(light.columnKeySet()));
            assertEquals(van.size(), light.size());
            assertEquals(van.isEmpty(), light.isEmpty());
            assertEquals(van.getClass(), ((StateTables.Light<TestState>) light).full().getClass());
        }
    }

    @Test
    void sameAnswersAsVanilla() throws Exception {
        check(BooleanProperty.create("a"), IntegerProperty.create("b", 0, 3), DirectionProperty.create("c", Direction.values()));
        check(IntegerProperty.create("power", 0, 15));
        check(BooleanProperty.create("x"), BooleanProperty.create("y"), BooleanProperty.create("z"));
    }

    @Test
    void propertylessState() throws Exception {
        check();
    }
}
