package ee.vance.antimatter.gui;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.instantkeys.KeyMappingInstantAccess;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

/**
 * Screen keys open their screen on the next frame ({@code ui.instantKeys}). Vanilla handles the inventory, chat,
 * command and advancements keys in the client tick, so a press waits for the next of 20 ticks a second: 25 ms on
 * average, up to 50 ms, before the screen is even set. Here, after a frame's ticks and before its render, a click of
 * one of those keys is handled with vanilla's own code for it, so the screen is drawn in that very frame.
 *
 * <p>Exact: it runs only where vanilla's {@code handleKeybinds} would run (no screen, no overlay, a player in a level)
 * and only when no other key has a click waiting, so no key is handled out of vanilla's order; the click is consumed
 * the way vanilla consumes it, and the tick then finds it gone, as if the tick had come a little earlier.
 */
public final class InstantKeys {
    public static long early;

    private InstantKeys() {
    }

    public static void beforeRender(Minecraft mc) {
        if (!Feature.INSTANT_KEYS.on()) {
            return;
        }
        try {
            if (mc.gui.screen() != null || mc.gui.overlay() != null || mc.player == null || mc.level == null || mc.gameMode == null) {
                return;
            }
            Options o = mc.options;
            int pending = (clicks(o.keyInventory) > 0 ? 1 : 0) + (clicks(o.keyAdvancements) > 0 ? 1 : 0) + (clicks(o.keyChat) > 0 ? 1 : 0)
                    + (clicks(o.keyCommand) > 0 ? 1 : 0);
            if (pending != 1) {
                return; // none, or two screen keys at once: vanilla's order decides, in the tick
            }
            KeyMapping key = clicks(o.keyInventory) > 0 ? o.keyInventory : clicks(o.keyAdvancements) > 0 ? o.keyAdvancements
                    : clicks(o.keyChat) > 0 ? o.keyChat : o.keyCommand;
            for (KeyMapping k : KeyMappingInstantAccess.antimatter$all().values()) {
                if (k != key && clicks(k) > 0) {
                    return;
                }
            }
            early++;
            // vanilla's handleKeybinds, the branch for this key
            if (key == o.keyInventory) {
                while (o.keyInventory.consumeClick()) {
                    if (mc.gameMode.isServerControlledInventory()) {
                        mc.player.sendOpenInventory();
                    } else {
                        mc.getTutorial().onOpenInventory();
                        mc.gui.setScreen(mc.player.hasInfiniteMaterials()
                                ? new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), o.operatorItemsTab().get())
                                : new InventoryScreen(mc.player));
                    }
                }
            } else if (key == o.keyAdvancements) {
                while (o.keyAdvancements.consumeClick()) {
                    mc.gui.setScreen(new AdvancementsScreen(mc.player.connection.getAdvancements()));
                }
            } else if (key == o.keyChat) {
                while (o.keyChat.consumeClick()) {
                    mc.gui.openChatScreen(ChatComponent.ChatMethod.MESSAGE);
                }
            } else if (mc.gui.screen() == null && mc.gui.overlay() == null && o.keyCommand.consumeClick()) {
                mc.gui.openChatScreen(ChatComponent.ChatMethod.COMMAND);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.INSTANT_KEYS, t);
        }
    }

    private static int clicks(KeyMapping k) {
        return ((KeyMappingInstantAccess) k).antimatter$clickCount();
    }

    public static String stats() {
        return "Instant screen keys: " + (!Feature.INSTANT_KEYS.on() ? "off" : early + " screens opened a tick early");
    }
}
