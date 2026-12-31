package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.brigadier.CommandDispatcher;
import ee.vance.antimatter.plain.PlainHooks;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

/** Our server command joins the game's. */
@Mixin(Commands.class)
abstract class CommandsMixin {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"))
    @SuppressWarnings("unchecked")
    private void antimatter$commands(Consumer<Object> game, Object dispatcher, Operation<Void> original) {
        original.call(game, dispatcher);
        PlainHooks.post(new RegisterCommandsEvent((CommandDispatcher<CommandSourceStack>) dispatcher));
    }
}
