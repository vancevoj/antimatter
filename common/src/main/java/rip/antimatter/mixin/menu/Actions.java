package rip.antimatter.mixin.menu;

import rip.antimatter.early.LiveButtons;
import rip.antimatter.early.MenuRoutes;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;
import java.util.List;

@Mixin(GuiScreen.class)
abstract class Actions implements MenuRoutes.Controls {
    @Shadow protected List<GuiButton> buttonList;
    @Shadow protected abstract void mouseClicked(int x, int y, int button) throws IOException;
    @Shadow protected abstract void mouseReleased(int x, int y, int button);

    @Inject(method = "setWorldAndResolution", at = @At("RETURN"))
    private void am$controls(CallbackInfo ci) {
        LiveButtons.remember((GuiScreen) (Object) this, buttonList);
    }

    @Override public List<GuiButton> am$buttons() { return buttonList; }
    @Override public void am$press(GuiButton button) { LiveButtons.click((GuiScreen) (Object) this, button); }
    @Override public void am$click(int x, int y) throws IOException {
        // Go through the game's normal press, including Forge pre, cancellation and post.
        mouseClicked(x, y, 0);
        mouseReleased(x, y, 0);
    }
}
