package rip.antimatter.mixin.language;

import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rip.antimatter.early.Say;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Antimatter speaks the language of the game, and its Spanish is for every country with that language. */
@Mixin(ClientLanguage.class)
abstract class ClientLanguageMixin {
    @Inject(method = "loadFrom", at = @At("HEAD"))
    private static void antimatter$language(ResourceManager files, List<String> codes, boolean rightToLeft, CallbackInfoReturnable<ClientLanguage> cir) {
        Say.language(codes.get(codes.size() - 1));
    }

    @ModifyArg(method = "loadFrom", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/ImmutableMap;copyOf(Ljava/util/Map;)Lcom/google/common/collect/ImmutableMap;", ordinal = 0, remap = false), index = 0, require = 0)
    private static Map<String, String> antimatter$words(Map<String, String> texts) {
        Map<String, String> mine = Say.byKey();
        if (mine.isEmpty()) return texts;
        Map<String, String> all = new HashMap<>(texts);
        all.putAll(mine);
        return all;
    }
}
