package ee.vance.antimatter.mixin.memids;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.Ids;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.VarHandle;

/**
 * Every ResourceLocation gets its namespace and path from the canonical copy of that string (see {@link Ids}).
 * The pack held 488k extra "minecraft", "chipped", "create"... namespace strings and 267k extra path strings.
 * Strings are immutable; the only difference is identity between equal strings, which vanilla already mixes
 * (literal "minecraft" from withDefaultNamespace next to parsed copies), so no code can rely on it.
 */
@Mixin(ResourceLocation.class)
public abstract class ResourceLocationMixin {
    @Shadow
    @Final
    @Mutable
    private String namespace;
    @Shadow
    @Final
    @Mutable
    private String path;

    @Inject(method = "<init>(Ljava/lang/String;Ljava/lang/String;Lnet/minecraft/resources/ResourceLocation$Dummy;)V", at = @At("RETURN"))
    private void antimatter$canonical(CallbackInfo ci) {
        if (Feature.MEM_IDS.on()) {
            try {
                this.namespace = Ids.namespace(this.namespace);
                this.path = Ids.path(this.path);
            } catch (Throwable t) {
                Guard.fail(Feature.MEM_IDS, t);
            }
        }
        // The two fields are no longer final (@Mutable): this is what the end of a constructor with final fields does,
        // so an identifier handed to another thread without a lock is still seen whole.
        VarHandle.releaseFence();
    }
}
