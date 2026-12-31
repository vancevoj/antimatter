package ee.vance.antimatter.plain;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import ee.vance.antimatter.Antimatter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.*;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** What the plain edition's own patches call. */
public final class PlainHooks {
    /** Setup steps a mod loader would run; here one after the other on the game thread. */
    public static final Bus SETUP = new Bus();

    private PlainHooks() {
    }

    public static <T extends Event> T post(T e) {
        return NeoForge.EVENT_BUS.post(e);
    }

    /** The window and the GL context exist, no resource has been loaded yet. */
    public static void start() {
        new Antimatter(SETUP, ModList.get().getModContainerById(Antimatter.ID).orElseThrow());
        if (ModList.get().isLoaded("antimatter_shaders")) {
            try {
                Class.forName("ee.vance.amshaders.AmShaders").getConstructor(net.neoforged.bus.api.IEventBus.class).newInstance(SETUP);
            } catch (Throwable t) {
                ee.vance.antimatter.core.Log.warn("Antimatter Shaders could not start: " + (t.getCause() == null ? t : t.getCause()));
            }
        }
        keys();
        SETUP.post(new FMLConstructModEvent());
        SETUP.post(new FMLCommonSetupEvent());
        SETUP.post(new FMLClientSetupEvent());
    }

    /** Key settings of add-ons: listed in Controls and read from the player's options file like Minecraft's own. */
    private static void keys() {
        var event = SETUP.post(new net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent());
        if (event.added.isEmpty()) return;
        var options = Minecraft.getInstance().options;
        for (var k : event.added) net.minecraft.client.KeyMapping.CATEGORY_SORT_ORDER.computeIfAbsent(k.getCategory(), c -> net.minecraft.client.KeyMapping.CATEGORY_SORT_ORDER.size() + 1);
        options.keyMappings = org.apache.commons.lang3.ArrayUtils.addAll(options.keyMappings, event.added.toArray(net.minecraft.client.KeyMapping[]::new));
        // Minecraft read its options before these keys existed: pick up just their lines.
        var file = Minecraft.getInstance().gameDirectory.toPath().resolve("options.txt");
        if (!java.nio.file.Files.isRegularFile(file)) return;
        try {
            for (String line : java.nio.file.Files.readAllLines(file)) {
                for (var k : event.added) {
                    String start = "key_" + k.getName() + ":";
                    if (line.startsWith(start)) k.setKey(com.mojang.blaze3d.platform.InputConstants.getKey(line.substring(start.length()).split(":")[0]));
                }
            }
        } catch (java.io.IOException | IllegalArgumentException unreadable) {
            ee.vance.antimatter.core.Log.warn("Key settings of add-ons could not be read: " + unreadable);
        }
        net.minecraft.client.KeyMapping.resetMapping();
    }

    public static void started() {
        SETUP.post(new FMLLoadCompleteEvent());
    }

    private static <T extends GuiEventListener & Renderable & NarratableEntry> void add(Screen s, GuiEventListener l) {
        @SuppressWarnings("unchecked") T t = (T) l;
        s.addRenderableWidget(t);
    }

    public static void addWidget(Screen s, GuiEventListener l) {
        add(s, l);
    }

    public static void removeWidget(Screen s, GuiEventListener l) {
        s.removeWidget(l);
    }

    private static CommandDispatcher<CommandSourceStack> commands;

    /** /antimatter is answered here and never sent to a server. */
    public static boolean command(String line) {
        if (!line.equals("antimatter") && !line.startsWith("antimatter ")) return false;
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        if (commands == null) {
            commands = new CommandDispatcher<>();
            post(new RegisterClientCommandsEvent(commands));
        }
        try {
            commands.execute(line, player.createCommandSourceStack());
        } catch (CommandSyntaxException e) {
            player.sendSystemMessage(Component.empty().append(ComponentUtils.fromMessage(e.getRawMessage())).withStyle(net.minecraft.ChatFormatting.RED));
        }
        return true;
    }
}
