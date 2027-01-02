package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import rip.antimatter.early.MenuKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class InstantKeys {

    @Unique private static boolean am$newPress(KeyBinding key) {
        int code = key.getKeyCode();
        return code > 0 && code < Keyboard.KEYBOARD_SIZE && !key.getIsKeyPressed() && MenuKey.pressed(code);
    }

    /** A single local menu press. Keep network inventory packets on the normal tick. */
    @Inject(method = "runGameLoop", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;updateCameraAndRender(F)V"))
    private void am$quick(CallbackInfo ci) {
        if (!Feature.INSTANT_KEYS.on()) return;
        MenuKey.poll();
        if (Keyboard.getNumKeyboardEvents() != 1 || MenuKey.waiting()) return;
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.currentScreen != null || mc.thePlayer == null || !mc.inGameHasFocus || mc.isGamePaused()
                || Keyboard.isKeyDown(Keyboard.KEY_F3) || !org.lwjgl.opengl.Display.isActive()) return;
        GameSettings o = mc.gameSettings;
        if (am$newPress(o.keyBindInventory)) {
            if (!mc.isSingleplayer() || mc.playerController.isRidingHorse()) return;
            mc.getNetHandler().addToSendQueue(new net.minecraft.network.play.client.C16PacketClientStatus(
                    net.minecraft.network.play.client.C16PacketClientStatus.EnumState.OPEN_INVENTORY_ACHIEVEMENT));
            mc.displayGuiScreen(new net.minecraft.client.gui.inventory.GuiInventory(mc.thePlayer));
            MenuKey.opened(mc.currentScreen, o.keyBindInventory.getKeyCode());
        } else if (o.chatVisibility != net.minecraft.entity.player.EntityPlayer.EnumChatVisibility.HIDDEN) {
            if (am$newPress(o.keyBindChat)) {
                mc.displayGuiScreen(new net.minecraft.client.gui.GuiChat());
                MenuKey.opened(mc.currentScreen, o.keyBindChat.getKeyCode());
            } else if (am$newPress(o.keyBindCommand)) {
                mc.displayGuiScreen(new net.minecraft.client.gui.GuiChat("/"));
                MenuKey.opened(mc.currentScreen, o.keyBindCommand.getKeyCode());
            }
        }
    }
}
