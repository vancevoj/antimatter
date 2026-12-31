package ee.vance.antimatter.mixin.hudbatch;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.Hud;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The name of an effect's icon is put together once, not for every icon in every frame. */
@Mixin(Hud.class)
abstract class EffectIconMixin {
    @Unique private static final Map<ResourceKey<MobEffect>, Identifier> antimatter$icons = new ConcurrentHashMap<>();

    @WrapMethod(method = "getMobEffectSprite")
    private static Identifier antimatter$icon(Holder<MobEffect> effect, Operation<Identifier> game) {
        ResourceKey<MobEffect> key = effect.unwrapKey().orElse(null);
        if (key == null) return game.call(effect);
        Identifier i = antimatter$icons.get(key);
        if (i == null) antimatter$icons.put(key, i = game.call(effect));
        return i;
    }
}
