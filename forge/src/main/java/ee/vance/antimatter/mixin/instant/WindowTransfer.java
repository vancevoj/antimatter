package ee.vance.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import ee.vance.antimatter.early.InstantWindow;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Window.class)
abstract class WindowTransfer {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/fml/loading/ImmediateWindowHandler;setupMinecraftWindow(Ljava/util/function/IntSupplier;Ljava/util/function/IntSupplier;Ljava/util/function/Supplier;Ljava/util/function/LongSupplier;)J"))
    private long antimatter$first(IntSupplier w, IntSupplier h, Supplier<String> title, LongSupplier monitor, Operation<Long> original) {
        return InstantWindow.adopt(w.getAsInt(), h.getAsInt(), title.get(), monitor.getAsLong(), 0,
                () -> original.call(w, h, title, monitor));
    }
}
