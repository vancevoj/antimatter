package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.commands.arguments.selector.options.EntitySelectorOptions;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code EntitySelectorOptions}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(EntitySelectorOptions.class)
public abstract class EntitySelectorOptionsLockMixin {
    @WrapMethod(method = "register(Ljava/lang/String;Lnet/minecraft/commands/arguments/selector/options/EntitySelectorOptions$Modifier;Ljava/util/function/Predicate;Lnet/minecraft/network/chat/Component;)V", require = 0)
    private static void antimatter$lock(String id, net.minecraft.commands.arguments.selector.options.EntitySelectorOptions.Modifier handler, java.util.function.Predicate<?> predicate, net.minecraft.network.chat.Component tooltip, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.SELECTOR_OPTIONS);
        try {
            original.call(id, handler, predicate, tooltip);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
