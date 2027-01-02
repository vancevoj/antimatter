package rip.antimatter.capes;

import rip.antimatter.early.Say;
import rip.antimatter.bench.Words;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Live;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.SkinCustomizationScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ScreenEvent;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class CapeScreen extends Screen {
    private static final String INFO = "Design a cape on vancevoj.com with your Minecraft profile. "
            + "Only players using Antimatter can see it.\n\nShowing capes checks published designs by account ID. "
            + "Opening the editor verifies your username with Minecraft and enables capes.";
    private final Screen back;
    private final String claim;
    private final String info;
    private Button editor, toggle, physics;
    private FutureTask<URI> opening;
    private long started;
    private int top, statusY;
    private String status = "";
    private boolean opened;

    public static void attach(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof SkinCustomizationScreen parent)) return;
        // Skin Customization still uses a grid of ordinary buttons on this client.
        for (var child : parent.children()) {
            if (child instanceof Button done && done.getMessage().equals(CommonComponents.GUI_DONE)) {
                int y = done.getY();
                done.setY(y + 24);
                event.addListener(Button.builder(Component.literal(Say.t("Antimatter Capes...")),
                        b -> Minecraft.getInstance().setScreen(new CapeScreen(parent)))
                        .bounds(parent.width / 2 - 155, y, 310, 20).build());
                return;
            }
        }
    }

    private CapeScreen(Screen back) {
        this(back, null);
    }

    public static CapeScreen afterReport(Screen back, String claim) {
        return new CapeScreen(back, claim);
    }

    private CapeScreen(Screen back, String claim) {
        super(Component.literal(Say.t(claim == null ? "Antimatter Capes" : Words.REDEEM_TITLE)));
        this.back = back;
        this.claim = claim;
        info = claim == null ? INFO
                : Words.REDEEM_TEXT;
    }

    @Override protected void init() {
        int textHeight = font.wordWrapHeight(info, 284);
        top = Math.max(4, (height - textHeight - 149) / 2);
        statusY = top + 30 + textHeight;
        int x = width / 2 - 146, y = statusY + 24;
        editor = addRenderableWidget(Button.builder(Component.empty(), b -> open())
                .bounds(x, y, 292, 20).build());
        toggle = addRenderableWidget(Button.builder(Component.empty(), b -> enable(!Config.showCapes))
                .bounds(x, y + 24, 292, 20).build());
        physics = addRenderableWidget(Button.builder(Component.empty(), b -> {
            Live.choose(List.of(Feature.CAPE_PHYSICS), !Config.fileValue(Feature.CAPE_PHYSICS));
            refresh();
        }).bounds(x, y + 48, 292, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(width / 2 - 100, y + 76, 200, 20).build());
        refresh();
    }

    private void refresh() {
        editor.active = opening == null && !Config.safeMode();
        toggle.active = editor.active;
        toggle.setMessage(Component.literal(Say.t("Show Antimatter Capes: " + (Config.showCapes ? "ON" : "OFF"))));
        // for Minecraft's own capes too, whatever the switch above says
        boolean free = !Guard.blocked(Feature.CAPE_PHYSICS) && !Config.safeMode();
        physics.active = free;
        physics.setMessage(Component.literal(Say.t("Cape Physics: " + (free && Config.fileValue(Feature.CAPE_PHYSICS) ? "ON" : "OFF"))));
        physics.setTooltip(Tooltip.create(Component.literal(Say.t(free ? "Capes swing and bend with the player's movement instead of turning as one stiff board."
                : "Cape Physics is not available in this session."))));
        editor.setMessage(Component.literal(Say.t(opening != null ? "Verifying profile..."
                : claim != null && !opened ? Words.REDEEM
                : Config.showCapes ? "Open cape designer..." : "Enable and open designer...")));
        if (Config.safeMode()) status = "Capes are unavailable in safe mode.";
    }

    private void enable(boolean value) {
        if (Config.showCapes != value) {
            Config.showCapes = value;
            Config.set("cosmetics.capes", Boolean.toString(value));
            if (!value) PlayerCapes.clear();
        }
        refresh();
    }

    private void open() {
        if (opening != null) return;
        var user = minecraft.getUser();
        if (user.getType() != User.Type.MSA || user.getProfileId() == null || user.getProfileId().version() != 4) {
            status = "Sign in to Minecraft with your Microsoft account first.";
            return;
        }
        var sessions = minecraft.getMinecraftSessionService();
        // Only the built-in Minecraft session service receives the access token.
        String redemption = opened ? null : claim;
        opening = new FutureTask<>(() -> CapeProtocol.redeem(user.getName(), hash ->
                sessions.joinServer(user.getGameProfile(), user.getAccessToken(), hash), redemption));
        started = System.nanoTime();
        status = "";
        rip.antimatter.plain.Old.background("Antimatter cape editor", opening);
        refresh();
    }

    @Override public void tick() {
        if (opening == null || minecraft.screen != this) return;
        if (!opening.isDone() && System.nanoTime() - started < TimeUnit.SECONDS.toNanos(30)) return;
        if (!opening.isDone()) opening.cancel(true);
        var result = opening;
        opening = null;
        status = claim != null && !opened ? "Could not redeem. Check your account and connection, then retry."
                : "Could not verify your profile. Check your connection and try again.";
        if (result.isDone() && !result.isCancelled()) {
            try {
                browse(result.get());
                opened = true;
                if (claim != null) CapeOwner.note(minecraft.getUser().getProfileId());
                enable(true);
                status = "Save in your browser, then choose Done to refresh your cape.";
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.CancellationException | java.util.concurrent.ExecutionException failed) {
                // The failure may include private details. Keep the generic verification message.
            } catch (IOException | SecurityException failure) {
                status = "Could not open your browser. Check your default browser and retry.";
            }
        }
        refresh();
    }

    // Minecraft's default opener logs the complete URL on failure, including the one-use ticket.
    private static void browse(URI uri) throws IOException {
        String link = uri.toASCIIString();
        ProcessBuilder opener = switch (Util.getPlatform()) {
            case WINDOWS -> new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", link);
            case OSX -> new ProcessBuilder("open", link);
            default -> new ProcessBuilder("xdg-open", link);
        };
        opener.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
                .start().getOutputStream().close();
    }

    @Override public void removed() {
        if (opening != null) opening.cancel(true);
        opening = null;
        if (opened) PlayerCapes.refresh(minecraft.getUser().getProfileId());
        super.removed();
    }

    @Override public void onClose() { minecraft.setScreen(back); }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        if (minecraft.level == null && !Config.themeGame) rip.antimatter.blur.MenuBlur.title(this, g);
        else renderBackground(g);
        super.render(g, mx, my, partial);
        g.drawCenteredString(font, title, width / 2, top + 4, 0xffffffff);
        g.drawWordWrap(font, Component.literal(Say.t(info)), width / 2 - 142, top + 22, 284, 0xffe2ebe9);
        g.drawWordWrap(font, Component.literal(Say.t(status)), width / 2 - 142, statusY, 284, 0xffa8e6de);
    }
}
