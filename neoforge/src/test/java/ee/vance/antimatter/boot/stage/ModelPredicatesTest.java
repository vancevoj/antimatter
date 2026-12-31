package ee.vance.antimatter.boot.stage;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.serialization.MapCodec;
import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;
import net.minecraft.client.renderer.block.model.MultiVariant;
import net.minecraft.client.renderer.block.model.multipart.Condition;
import net.minecraft.client.renderer.block.model.multipart.KeyValueCondition;
import net.minecraft.client.renderer.block.model.multipart.Selector;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class ModelPredicatesTest {
    private static final class State extends StateHolder<String, State> {
        State(String owner, Reference2ObjectArrayMap<Property<?>, Comparable<?>> values, MapCodec<State> codec) {
            super(owner, values, codec);
        }
    }

    private static StateDefinition<String, State> definition(Property<?>... properties) {
        return new StateDefinition.Builder<String, State>("block").add(properties).create(owner -> null, State::new);
    }

    private final Condition condition = new KeyValueCondition("powered", "true");
    private final Selector selector = new Selector(condition, new MultiVariant(List.of()));
    private final StateDefinition<String, State> first = definition(BooleanProperty.create("powered"),
            IntegerProperty.create("power", 0, 3), DirectionProperty.create("direction", Direction.values()));

    @Test
    void reusesTheParserButTestsEveryState() {
        int[] counts = new int[2];
        Operation<Predicate<BlockState>> original = args -> {
            assertSame(selector, args[0]);
            assertSame(first, args[1]);
            counts[0]++;
            return state -> ++counts[1] % 2 == 0;
        };
        try (var pass = new ModelPredicates()) {
            for (int i = 1; i <= 100; i++) {
                assertEquals(i % 2 == 0, pass.resolve(selector, condition, first, original).test(null));
            }
        }
        assertArrayEquals(new int[] {1, 100}, counts);
        try (var reload = new ModelPredicates()) {
            assertFalse(reload.resolve(selector, condition, first, original).test(null));
        }
        assertArrayEquals(new int[] {2, 101}, counts);
    }

    @Test
    void discardsThePreviousBlockAndKeepsSimilarConditionsDistinct() {
        var second = definition(BooleanProperty.create("powered"));
        var similar = new KeyValueCondition("powered", "true");
        var alternative = new Selector(similar, new MultiVariant(List.of()));
        int[] calls = {0};
        Operation<Predicate<BlockState>> original = args -> {
            int index = ++calls[0];
            return state -> index == 1;
        };
        try (var pass = new ModelPredicates()) {
            assertTrue(pass.resolve(selector, condition, first, original).test(null));
            assertFalse(pass.resolve(alternative, similar, first, original).test(null));
            assertTrue(pass.resolve(selector, condition, first, original).test(null));
            assertFalse(pass.resolve(selector, condition, second, original).test(null));
            assertFalse(pass.resolve(selector, condition, first, original).test(null));
        }
        assertEquals(4, calls[0]);
    }

    @Test
    void rebuildsCustomConditionsAndDefinitionsWithCustomProperties() {
        var custom = definition(new BooleanProperty("powered") {});
        Condition dynamic = ignored -> state -> true;
        var dynamicSelector = new Selector(dynamic, new MultiVariant(List.of()));
        int[] calls = {0};
        Operation<Predicate<BlockState>> original = args -> {
            calls[0]++;
            return state -> false;
        };
        try (var pass = new ModelPredicates()) {
            for (int i = 0; i < 5; i++) {
                pass.resolve(selector, condition, custom, original);
                pass.resolve(dynamicSelector, dynamic, first, original);
            }
        }
        assertEquals(10, calls[0]);
    }

    @Test
    void originalFailureEscapesOncePerAttemptAndNeverPopulatesTheCache() {
        int[] attempts = {0};
        RuntimeException failure = new IllegalArgumentException("unknown property");
        try (var pass = new ModelPredicates()) {
            for (int i = 1; i <= 3; i++) {
                assertSame(failure, assertThrows(IllegalArgumentException.class,
                        () -> pass.resolve(selector, condition, first, args -> {
                            attempts[0]++;
                            throw failure;
                        })));
                assertEquals(i, attempts[0]);
            }
        }
    }
}
