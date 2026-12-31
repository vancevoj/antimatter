package ee.vance.antimatter.mixin.instantnav;

import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game's own walk over every option (the one load and save use), to apply what was changed in the early menus. */
@Mixin(Options.class)
public interface OptionsAccess {
    @Invoker("processOptions")
    void antimatter$process(Options.FieldAccess access);
}
