package ee.vance.antimatter.mixin.cull;

import ee.vance.antimatter.cull.CullSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A compiled section made inside a rebuild task carries that task's number. */
@Mixin(SectionRenderDispatcher.CompiledSection.class)
public abstract class CompiledSectionCullMixin implements CullSection.Compiled {
    @Unique
    private long antimatter$cullTask;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$cullMadeBy(CallbackInfo ci) {
        antimatter$cullTask = CullSection.RUNNING.get()[0];
    }

    @Override
    public long antimatter$cullTask() {
        return antimatter$cullTask;
    }
}
