package ee.vance.antimatter.mixin.prewarm;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** ui.prewarm: the game's own way to fill all tabs. Fabric API gives out the pages at its end, so nobody may go round it. */
@Mixin(CreativeModeTabs.class)
public interface TabsAccess {
    @Invoker("buildAllTabContents")
    static void antimatter$buildAll(CreativeModeTab.ItemDisplayParameters with) {
        throw new AssertionError();
    }
}
