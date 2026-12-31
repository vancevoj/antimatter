package ee.vance.antimatter.mixin.textorder;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Whether a component already holds its own visual order for the current language (then vanilla's cache answers). */
@Mixin(MutableComponent.class)
public interface MutableComponentOrderAccess {
    @Accessor("decomposedWith")
    Language antimatter$decomposedWith();
}
