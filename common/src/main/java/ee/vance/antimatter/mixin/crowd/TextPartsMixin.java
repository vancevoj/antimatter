package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * A translated text takes itself apart when it is first asked and notes the language before the parts are there. The cores of the crowd write names, and
 * texts are shared (the prefix of a team): a second core that came at that moment found the text done and empty.
 */
@Mixin(TranslatableContents.class)
abstract class TextPartsMixin {
    /** The language the parts are complete in. */
    @Unique private volatile Language antimatter$whole;

    @WrapMethod(method = "decompose")
    private void antimatter$one(Operation<Void> game) {
        Language now = Language.getInstance();
        if (antimatter$whole == now) return;
        synchronized (this) {
            if (antimatter$whole == now) return;
            game.call();
            if (Language.getInstance() == now) antimatter$whole = now;
        }
    }
}
