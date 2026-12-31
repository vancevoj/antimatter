package ee.vance.antimatter.mixin.crowd;

import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Banner and shield patterns are looked up in two tables that fill themselves on first use: by any core of the crowd. */
@Mixin(Sheets.class)
abstract class SheetsCrowdMixin {
    @Shadow @Final @Mutable private static Map<Identifier, SpriteId> BANNER_SPRITES;
    @Shadow @Final @Mutable private static Map<Identifier, SpriteId> SHIELD_SPRITES;

    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void antimatter$shared(CallbackInfo ci) {
        BANNER_SPRITES = new ConcurrentHashMap<>(BANNER_SPRITES);
        SHIELD_SPRITES = new ConcurrentHashMap<>(SHIELD_SPRITES);
    }
}
