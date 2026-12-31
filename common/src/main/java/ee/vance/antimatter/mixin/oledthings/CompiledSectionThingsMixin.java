package ee.vance.antimatter.mixin.oledthings;

import ee.vance.antimatter.oled.OledSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A compiled section made inside a rebuild task carries that task's number. */
@Mixin(SectionRenderDispatcher.CompiledSection.class)
public abstract class CompiledSectionThingsMixin implements OledSection.Compiled {
    @Unique
    private long antimatter$oledTask;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$oledMadeBy(CallbackInfo ci) {
        antimatter$oledTask = OledSection.RUNNING.get()[0];
        if (antimatter$oledTask != 0) {
            OledSection.COUNTS.incrementAndGet(1);
        }
    }

    @Override
    public long antimatter$oledTask() {
        return antimatter$oledTask;
    }
}
