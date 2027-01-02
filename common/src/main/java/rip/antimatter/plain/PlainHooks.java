package rip.antimatter.plain;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import rip.antimatter.Antimatter;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.server.permissions.PermissionSet;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.*;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** What the plain edition's own patches call. */
public final class PlainHooks {
    /** Setup steps a mod loader would run; here one after the other on the game thread. */
    public static final Bus SETUP = new Bus();
    private static CommandDispatcher<CommandSourceStack> commands;

    private PlainHooks() {
    }

    public static <T extends Event> T post(T e) {
        return NeoForge.EVENT_BUS.post(e);
    }

    /** The window and the graphics device exist, no resource has been loaded yet. */
    public static void start() {
        new Antimatter(SETUP, ModList.get().getModContainerById(Antimatter.ID).orElseThrow());
        rip.antimatter.start.Start.pump();   // the picture of the start goes on in between
        if (ModList.get().isLoaded("antimatter_shaders")) {
            try {
                Class.forName("rip.antimatter.shaders.AmShaders").getConstructor(net.neoforged.bus.api.IEventBus.class).newInstance(SETUP);
            } catch (Throwable t) {
                rip.antimatter.core.Log.warn("Antimatter Shaders could not start: " + (t.getCause() == null ? t : t.getCause()));
            }
        }
        rip.antimatter.start.Start.pump();
        keys();
        SETUP.post(new FMLConstructModEvent());
        SETUP.post(new FMLCommonSetupEvent());
        rip.antimatter.start.Start.pump();
        SETUP.post(new FMLClientSetupEvent());
    }

    private static java.util.List<String> written = java.util.List.of();

    /** Minecraft writes its options once as soon as it has read them, and leaves out every key it does not know by then. Called before it does. */
    public static void readKeys(java.nio.file.Path options) {
        if (!java.nio.file.Files.isRegularFile(options)) return;
        try (var lines = java.nio.file.Files.lines(options)) {
            written = lines.filter(l -> l.startsWith("key_")).toList();
        } catch (java.io.IOException | java.io.UncheckedIOException unreadable) {
            rip.antimatter.core.Log.warn("Key settings of add-ons could not be read: " + unreadable);
        }
    }

    /** Key settings of add-ons: listed in Controls and read from the player's options file like Minecraft's own. */
    private static void keys() {
        var event = SETUP.post(new net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent());
        if (event.added.isEmpty()) return;
        var options = Minecraft.getInstance().options;
        options.keyMappings = org.apache.commons.lang3.ArrayUtils.addAll(options.keyMappings, event.added.toArray(net.minecraft.client.KeyMapping[]::new));
        // Minecraft read its options before these keys existed: pick up just their lines.
        for (String line : written) {
            for (var k : event.added) {
                String start = "key_" + k.getName() + ":";
                if (!line.startsWith(start)) continue;
                try {
                    k.setKey(com.mojang.blaze3d.platform.InputConstants.getKey(line.substring(start.length()).split(":")[0]));
                } catch (IllegalArgumentException unreadable) {
                    rip.antimatter.core.Log.warn("A key setting of an add-on could not be read: " + unreadable);
                }
            }
        }
        written = java.util.List.of();
        net.minecraft.client.KeyMapping.resetMapping();
    }

    public static void started() {
        SETUP.post(new FMLLoadCompleteEvent());
    }

    @SuppressWarnings("unchecked")
    private static <T extends GuiEventListener & Renderable & NarratableEntry> void add(Screen s, GuiEventListener l) {
        s.addRenderableWidget((T) l);
    }

    public static void addWidget(Screen s, GuiEventListener l) {
        add(s, l);
    }

    public static void removeWidget(Screen s, GuiEventListener l) {
        s.removeWidget(l);
    }

    /** /antimatter is answered here and never sent to a server, except its part about the simulation. */
    public static boolean command(String line) {
        if (!line.equals("antimatter") && !line.startsWith("antimatter ")) return false;
        if (line.equals("antimatter sim") || line.startsWith("antimatter sim ")) return false; // the server's own part (sim/SimSetup)
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return false;
        if (commands == null) {
            commands = new CommandDispatcher<>();
            post(new RegisterClientCommandsEvent(commands));
        }
        CommandSource chat = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                player.sendSystemMessage(message);
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        try {
            commands.execute(line, new CommandSourceStack(chat, player.position(), player.getRotationVector(), null, PermissionSet.NO_PERMISSIONS, player.getDisplayName(), null));
        } catch (CommandSyntaxException e) {
            player.sendSystemMessage(Component.empty().append(ComponentUtils.fromMessage(e.getRawMessage())).withStyle(ChatFormatting.RED));
        }
        return true;
    }
}
