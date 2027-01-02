package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class InstantKeys {
    @Shadow private void runTickKeyboard() { throw new AssertionError(); }
    @Unique private boolean am$earlyKey;

    @Unique private static boolean am$newPress(KeyBinding key) {
        int code = key.getKeyCode();
        return code > 0 && code < Keyboard.KEYBOARD_SIZE && !key.isKeyDown() && Keyboard.isKeyDown(code);
    }

    /** Consume just one pending menu event through the normal game keyboard handler. Leave chords and repeats alone. */
    @Inject(method = "runGameLoop", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/EntityRenderer;updateCameraAndRender(FJ)V"))
    private void am$quick(CallbackInfo ci) {
        if (!Feature.INSTANT_KEYS.on() || Keyboard.getNumKeyboardEvents() != 1) return;
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.currentScreen != null || mc.player == null || !mc.inGameHasFocus || mc.isGamePaused()
                || Keyboard.isKeyDown(Keyboard.KEY_F3) || !org.lwjgl.opengl.Display.isActive()) return;
        GameSettings o = mc.gameSettings;
        if (!am$newPress(o.keyBindInventory) && !am$newPress(o.keyBindChat)
                && !am$newPress(o.keyBindCommand) && !am$newPress(o.keyBindAdvancements)) return;
        am$earlyKey = true;
        try { runTickKeyboard(); }
        finally { am$earlyKey = false; }
    }

    @Inject(method = "processKeyBinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/entity/EntityPlayerSP;isHandActive()Z", ordinal = 0), cancellable = true)
    private void am$leaveClicksForTick(CallbackInfo ci) {
        if (am$earlyKey) ci.cancel();
    }
}
