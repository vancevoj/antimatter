package ee.vance.antimatter.mixin.weather;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.modern.WeatherColumns;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

/** render.weatherCache: see {@link WeatherColumns}. */
@Mixin(WeatherEffectRenderer.class)
abstract class WeatherColumnsMixin {
    @WrapMethod(method = "extractRenderState")
    private void antimatter$columns(ClientLevel level, float partial, Vec3 camera, WeatherRenderState state, Operation<Void> game) {
        if (!WeatherColumns.extract(level, partial, camera, state, to -> game.call(level, partial, camera, to))) game.call(level, partial, camera, state);
    }

    @WrapMethod(method = "prepareInstances")
    private void antimatter$write(VertexConsumer to, List<WeatherEffectRenderer.ColumnInstance> columns, Vec3 camera, float maxAlpha, int radius, float intensity, Operation<Void> game) {
        if (!WeatherColumns.write(to, columns, camera, maxAlpha, radius, intensity, (b, l) -> game.call(b, l, camera, maxAlpha, radius, intensity))) game.call(to, columns, camera, maxAlpha, radius, intensity);
    }
}
