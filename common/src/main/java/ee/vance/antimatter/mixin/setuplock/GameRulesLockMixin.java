package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code GameRules}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(GameRules.class)
public abstract class GameRulesLockMixin {
    @WrapMethod(method = "register(Ljava/lang/String;Lnet/minecraft/world/level/GameRules$Category;Lnet/minecraft/world/level/GameRules$Type;)Lnet/minecraft/world/level/GameRules$Key;", require = 0)
    private static net.minecraft.world.level.GameRules.Key<?> antimatter$lock(String name, net.minecraft.world.level.GameRules.Category category, net.minecraft.world.level.GameRules.Type<?> type, Operation<net.minecraft.world.level.GameRules.Key<?>> original) {
        boolean held = SetupLock.enter(SetupLock.Site.GAME_RULES);
        try {
            return original.call(name, category, type);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
