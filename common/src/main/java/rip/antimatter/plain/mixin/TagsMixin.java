package rip.antimatter.plain.mixin;

import rip.antimatter.plain.PlainHooks;
import net.minecraft.core.MappedRegistry;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every way tags can change ends here: data pack load, world join, the server's tag packet. */
@Mixin(MappedRegistry.class)
abstract class TagsMixin {
    @Inject(method = "refreshTagsInHolders", at = @At("RETURN"))
    private void antimatter$tags(CallbackInfo ci) {
        PlainHooks.post(new TagsUpdatedEvent(null, false));
    }
}
