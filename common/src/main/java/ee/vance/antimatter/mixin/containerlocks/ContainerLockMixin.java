package ee.vance.antimatter.mixin.containerlocks;

import ee.vance.antimatter.memory.WriterCheck;
import net.minecraft.util.ThreadingDetector;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/**
 * Every section has two block containers, and each noticed with a semaphore and a lock of its own (six objects, taken twice for
 * every written block) when two threads write to it at once. Here it is one number in the container ({@link WriterCheck}).
 * Containers that hold a single block (air above the land) also share the object that says "no numbers needed".
 */
@Mixin(PalettedContainer.class)
public abstract class ContainerLockMixin {
    @Unique private volatile int antimatter$held;
    @Unique private static final VarHandle antimatter$HELD;

    static {
        try {
            antimatter$HELD = MethodHandles.lookup().findVarHandle(PalettedContainer.class, "antimatter$held", int.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @Redirect(method = "<init>*", at = @At(value = "NEW", target = "net/minecraft/util/ThreadingDetector"))
    private ThreadingDetector antimatter$none(String name) {
        return WriterCheck.NONE;
    }

    @Redirect(method = "acquire", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ThreadingDetector;checkAndLock()V"))
    private void antimatter$begin(ThreadingDetector none) {
        if (!antimatter$HELD.compareAndSet((PalettedContainer<?>) (Object) this, 0, 1)) antimatter$second();
    }

    @Redirect(method = "release", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ThreadingDetector;checkAndUnlock()V"))
    private void antimatter$end(ThreadingDetector none) {
        if (!antimatter$HELD.compareAndSet((PalettedContainer<?>) (Object) this, 1, 0) && antimatter$held == 2) WriterCheck.report(this);
    }

    @Unique
    private void antimatter$second() {
        while (antimatter$held != 2) {
            WriterCheck.noted(this);
            if (antimatter$HELD.compareAndSet((PalettedContainer<?>) (Object) this, 1, 2)) break;
            if (antimatter$HELD.compareAndSet((PalettedContainer<?>) (Object) this, 0, 1)) {
                WriterCheck.forget(this);
                return;
            }
        }
        WriterCheck.fail(this);
    }

    @Redirect(method = {"createOrReuseData", "unpack"}, at = @At(value = "NEW", target = "net/minecraft/util/ZeroBitStorage"))
    private static ZeroBitStorage antimatter$empty(int size) {
        return WriterCheck.empty(size);
    }
}
