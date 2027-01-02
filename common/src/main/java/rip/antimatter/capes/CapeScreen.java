package rip.antimatter.capes;

import rip.antimatter.bench.Words;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.early.GlowBench;
import rip.antimatter.early.PanelScreen;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.Session;
import org.lwjgl.Sys;
import java.net.URI;
import java.util.List;
import java.util.concurrent.FutureTask;

public final class CapeScreen extends PanelScreen {
    private static final String INFO = "Design a cape on vancevoj.com with your Minecraft profile. "
            + "Only players using Antimatter can see it.\n\nShowing capes checks published designs by account ID. "
            + "Opening the editor verifies your username with Minecraft and enables capes.";

    private final String claim;
    private boolean opened;
    private String status = "";
    private FutureTask<URI> opening;
    private long started;

    public CapeScreen(GuiScreen parent, String claim) {
        super(parent);
        this.claim = claim;
    }

    @Override protected boolean settingsTheme() { return false; }
    @Override protected String version() { return null; }

    private void open() {
        if (opening != null) return;
        Session user = mc.getSession();
        if (user.getProfile().getId() == null || user.getProfile().getId().version() != 4 || "0".equals(user.getToken())) {
            status = "Sign in to Minecraft with your Microsoft account first.";
            return;
        }
        final String code = opened ? null : claim;
        com.mojang.authlib.minecraft.MinecraftSessionService sessions = mc.getSessionService();
        opening = new FutureTask<>(() -> CapeProtocol.redeem(user.getUsername(), hash ->
                sessions.joinServer(user.getProfile(), user.getToken(), hash), code));
        started = System.nanoTime();
        status = "";
        Thread thread = new Thread(opening, "Antimatter cape editor");
        thread.setDaemon(true);
        thread.start();
    }
    static boolean enabled() { return "true".equals(Config.text("cosmetics.capes", "false")); }

    @Override public void updateScreen() {
        if (opening == null || !opening.isDone() && System.nanoTime() - started < 30000000000L) return;
        try {
            if (!opening.isDone()) opening.cancel(true);
            URI link = opening.get();
            if (!Sys.openURL(link.toASCIIString())) {
                status = "Could not open your browser. Check your default browser and retry.";
                return;
            }
            Config.set("cosmetics.capes", "true");
            if (claim != null) CapeOwner.note(mc.getSession().getProfile().getId());
            opened = true;
            status = "Save in your browser, then choose Done to refresh your cape.";
        } catch (Exception error) {
            status = claim != null && !opened ? "Could not redeem. Check your account and connection, then retry."
                    : "Could not verify your profile. Check your connection and try again.";
        } finally { opening = null; }
    }

    @Override protected void paint() {
        List<String> lines = GlowBench.lines(pen, claim == null ? INFO : Words.REDEEM_TEXT, 284);
        int th = 9 * lines.size(), top = Math.max(4, (height - th - 149) / 2);
        int middle = width / 2, x = middle - 146, y = Math.min(height - 100, top + 54 + th);
        center(claim == null ? "Antimatter Capes" : Words.REDEEM_TITLE, middle, top + 4, 0xffffffff);
        for (int i = 0; i < lines.size(); i++) pen.text(lines.get(i), middle - 142, top + 22 + i * 9, 1, 0xffe2ebe9);
        boolean allowed = !Boolean.getBoolean("antimatter.safe") && opening == null;
        boolean own = enabled();
        String label = opening != null ? "Verifying profile..." : claim != null && !opened ? Words.REDEEM :
                own ? "Open cape designer..." : "Enable and open designer...";
        String message = Boolean.getBoolean("antimatter.safe") ? "Capes are unavailable in safe mode." : status;
        if (!message.isEmpty()) {
            int line = y - 24;
            for (String part : GlowBench.lines(pen, message, 284)) {
                pen.text(part, middle - 142, line, 1, 0xffa8e6de);
                line += 9;
            }
        }
        button("editor", x, y, 292, label, allowed ? this::open : null);
        toggle("show", x, y + 24, 292, "Show Antimatter Capes", own,
                allowed ? () -> {
                    Config.set("cosmetics.capes", Boolean.toString(!own));
                    if (own) PlayerCapes.clear();
                } : null);
        boolean free = !Boolean.getBoolean("antimatter.safe") && !rip.antimatter.core.Guard.blocked(Feature.CAPE_PHYSICS)
                && !rip.antimatter.core.Guard.failed(Feature.CAPE_PHYSICS);
        toggle("physics", x, y + 48, 292, "Cape Physics", free && Feature.CAPE_PHYSICS.on(), free ? () -> {
            Config.edit(Feature.CAPE_PHYSICS.id, Boolean.toString(!Feature.CAPE_PHYSICS.on()));
            Config.flush();
        } : null);
        tip("physics", free ? "Capes swing and bend with the player's movement instead of turning as one stiff board."
                : "Cape Physics is not available in this session.");
        button("done", middle - 100, y + 76, 200, "Done", this::dismiss);
    }
    @Override public void onGuiClosed() {
        if (opening != null) opening.cancel(true);
        opening = null;
        if (opened && enabled()) PlayerCapes.refresh(mc.getSession().getProfile().getId());
        super.onGuiClosed();
    }
}
