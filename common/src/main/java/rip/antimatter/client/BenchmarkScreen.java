package rip.antimatter.client;

import rip.antimatter.bench.*;
import rip.antimatter.capes.CapeOwner;
import rip.antimatter.capes.CapeScreen;
import rip.antimatter.core.Config;
import rip.antimatter.early.Glow;
import rip.antimatter.early.Old;
import rip.antimatter.early.GlowBench;
import rip.antimatter.early.PanelScreen;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.lwjgl.Sys;
import org.lwjgl.input.Keyboard;

public final class BenchmarkScreen extends PanelScreen {
    private enum Page { START, PAUSED, RESULT, SEND }
    private static final int WIDTH = 310;
    private final Page page;
    private final Result result;
    private String note;
    private CompletableFuture<String> picture;
    private CompletableFuture<Upload.Reply> sending;
    private static Result sent;
    private static Upload.Reply reply;
    private boolean started;

    private BenchmarkScreen(Page page, GuiScreen parent, Result result, String note) {
        super(parent);
        this.page = page;
        this.result = result;
        this.note = note;
    }
    public static BenchmarkScreen start(GuiScreen parent, String note) {
        return new BenchmarkScreen(Page.START, parent, null, note);
    }
    public static BenchmarkScreen result(Result result) {
        return new BenchmarkScreen(Page.RESULT, new GuiMainMenu(), result, result.note);
    }
    public static BenchmarkScreen paused() { return new BenchmarkScreen(Page.PAUSED, null, null, null); }

    private void begin() {
        started = true;
        note = null;
        Bench.start();
    }

    private boolean owner() { return CapeOwner.has(mc.getSession().getProfile().getId()); }
    private boolean arrived() { return sent == result && reply != null && reply.kind() == Upload.Kind.ARRIVED; }
    private boolean gift() { return arrived() && reply.claim() != null && !owner(); }
    private void next() {
        if (gift()) show(new CapeScreen(this, reply.claim()));
        else show(new BenchmarkScreen(Page.SEND, this, result, null));
    }
    private static boolean agreed() { return "true".equals(Config.text("bench.agreed", "false")); }

    /** What stands above the field for the feedback. What a report holds only until it has been agreed to. */
    private List<String> sendWords() {
        String[] about = owner() ? Words.SEND_TEXT : Words.GET_TEXT;
        return agreed() ? Old.list(about[0], Words.FEEDBACK) : Old.list(about[0], about[1], Words.FEEDBACK);
    }

    /** The height of the small line above the buttons. */
    private int small() {
        return note == null && agreed() ? 0 : 10 * GlowBench.lines(pen, note != null ? note : Words.SMALL, WIDTH).size();
    }

    private int field() {
        int y = top() + 14;
        for (String s : sendWords()) y += 10 * GlowBench.lines(pen, s, WIDTH).size() + 6;
        return y;
    }

    private int room() { return Old.clamp(height - 27 - 25 - 14 - small() - field(), 30, 84); }

    private void write(Glow.Canvas c, int x, boolean plain) {
        int y = field(), h = room(), most = Math.max(1, (h - 8) / 10);
        if (plain) {
            c.quad(x, y, x + WIDTH, y + h, 0xffa0a0a0, 0xffa0a0a0, 0xffa0a0a0, 0xffa0a0a0);
            c.quad(x + 1, y + 1, x + WIDTH - 1, y + h - 1, 0xff000000, 0xff000000, 0xff000000, 0xff000000);
        } else Glow.field(c, state("words"), x, y, WIDTH, h, true);
        if (result.feedback.isEmpty()) c.text(Words.FEEDBACK_HINT, x + 5, y + 5, 1, 0xff8a9096);
        boolean cursor = (System.nanoTime() / 350000000L & 1) == 0;
        List<String> lines = written();
        for (int from = Math.max(0, lines.size() - most), i = from; i < lines.size(); i++)
            c.text(lines.get(i) + (cursor && i == lines.size() - 1 ? "_" : ""), x + 5, y + 5 + 10 * (i - from), 1, 0xfff7f9ff);
    }

    /** As it was typed: nothing of it is looked up or translated. */
    private List<String> written() {
        List<String> out = new java.util.ArrayList<>();
        for (String line : result.feedback.split("\n", -1)) {
            StringBuilder now = new StringBuilder();
            int space = -1;
            for (int i = 0; i < line.length(); i++) {
                now.append(line.charAt(i));
                if (line.charAt(i) == ' ') space = now.length();
                if (mc.fontRendererObj.getStringWidth(now.toString()) <= WIDTH - 18) continue;
                int cut = space > 0 && space < now.length() ? space : now.length() - 1;
                out.add(now.substring(0, cut));
                now.delete(0, cut);
                space = -1;
            }
            out.add(now.toString());
        }
        return out;
    }

    private void type(String s) {
        String all = (result.feedback + s).replace("\r\n", "\n").replace('\r', '\n');
        if (all.length() <= Words.FEEDBACK_MOST) result.feedback = all;
    }

    @Override protected void keyTyped(char c, int key) {
        if (page != Page.SEND || key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_TAB) super.keyTyped(c, key);
        else if (key == Keyboard.KEY_V && isCtrlKeyDown()) type(getClipboardString());
        else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) type("\n");
        else if (key == Keyboard.KEY_BACK) {
            String s = result.feedback;
            int cut = isCtrlKeyDown() ? Math.max(s.trim().lastIndexOf(' ') + 1, 0) : s.isEmpty() ? 0 : s.offsetByCodePoints(s.length(), -1);
            result.feedback = s.substring(0, cut);
        } else if (c >= ' ' && c != 127) type(String.valueOf(c));
    }

    private void agree() {
        if (!agreed()) Config.set("bench.agreed", "true");
        mc.displayGuiScreen(parent);
        ((BenchmarkScreen) parent).send();
    }
    private void send() {
        if (sending != null || arrived() || !result.sendable()) return;
        note = Words.SENDING;
        sending = Upload.send(result.report());
    }
    private void read() {
        try { Sys.openURL(Shot.report(result).toUri().toString()); }
        catch (Exception failure) { note = "The report could not be opened, it is in .antimatter/benchmark in the game folder."; }
    }
    @Override public void updateScreen() {
        if (picture != null && picture.isDone()) {
            note = picture.getNow("");
            picture = null;
        }
        if (sending != null && sending.isDone()) {
            sent = result;
            reply = sending.join();
            sending = null;
            note = Words.about(reply, owner());
        }
    }
    @Override protected void dismiss() {
        if (page == Page.PAUSED || started) { Bench.stop(); return; }
        if (mc.theWorld == null && !(parent instanceof BenchmarkScreen) && Bench.back(mc)) return;
        super.dismiss();
    }
    private int top() { return Math.max(24, height / 2 - 108); }
    private String intro() {
        return "Measures your frame rate in a new world that is deleted afterwards. Your worlds and settings stay as they are."
                + (mc.theWorld == null ? "" : mc.getIntegratedServer() == null ? " You leave the server first." :
                " Your world is closed first and opened again at the end.");
    }
    private int below() { return top() + 24 + 10 * GlowBench.lines(pen, intro(), WIDTH).size(); }
    private String about() { return "This takes about " + Bench.minutes(false) + " minutes."; }
    @Override protected String version() { return null; }
    @Override protected void paint() {
        int x = width / 2 - WIDTH / 2, half = WIDTH / 2 - 5, foot = height - 27;
        switch (page) {
            case START: {
                boolean last = Bench.last() != null;
                int w = last ? (WIDTH - 10) / 3 : half;
                button("start", x, foot, w, "Start", started ? null : this::begin);
                if (last) button("last", x + w + 5, foot, w, "Last Result", started ? null :
                        () -> show(new BenchmarkScreen(Page.RESULT, this, Bench.last(), Bench.last().note)));
                button("back", x + WIDTH - w, foot, w, started ? "Cancel" : "Back", this::dismiss);
                break;
            }
            case PAUSED:
                button("continue", x, height / 2 + 16, half, "Continue", Bench::go);
                button("stop", x + half + 10, height / 2 + 16, half, "Stop", Bench::stop);
                break;
            case RESULT: {
                int third = (WIDTH - 10) / 3;
                button("copy", x, foot - 25, third + 4, "Copy Screenshot", picture == null ? () -> picture = Shot.copy(result) : null);
                button("save", x + third + 9, foot - 25, third - 26, "Save", picture == null ? () -> picture = Shot.save(result) : null);
                button("send", x + 2 * third - 12, foot - 25, WIDTH - 2 * third + 12,
                        gift() ? Words.MINE : owner() ? Words.SEND : Words.GET, result.sendable() && sending == null && (gift() || !arrived()) ? this::next : null);
                button("again", x, foot, half, "Run Again", () -> show(start(parent, null)));
                button("done", x + half + 10, foot, half, "Done", this::dismiss);
                break;
            }
            case SEND:
                button("agree", x, foot - 25, WIDTH, agreed() ? Words.SEND_NOW : Words.AGREE, this::agree);
                button("read", x, foot, half, Words.READ, this::read);
                button("back", x + half + 10, foot, half, Words.BACK, this::dismiss);
                break;
        }
        draw(pen, !theme);
    }

    private void draw(Glow.Canvas c, boolean plain) {
        float x = width / 2f - WIDTH / 2f;
        switch (page) {
            case START: {
                int y = top();
                GlowBench.title(c, "Benchmark", width / 2f, y - 14, 1.5f, plain);
                GlowBench.words(c, GlowBench.lines(c, intro(), WIDTH), x, y + 12, .75f, plain);
                List<String[]> tests = Bench.about(false);
                float list = below() + 6, at = list + GlowBench.tests(c, tests, x, list, WIDTH, height < 260 ? 13 : 17, plain) + 7;
                if (started) {
                    GlowBench.words(c, Old.list("Opening the world"), x, at, .95f, plain);
                    GlowBench.busy(c, x, at + 12, WIDTH, -1, plain);
                } else GlowBench.words(c, GlowBench.lines(c, note != null ? note : about(), WIDTH), x, at, note != null ? .95f : .6f, plain);
                break;
            }
            case PAUSED: {
                GlowBench.title(c, "Benchmark Paused", width / 2f, height / 2f - 40, 1.5f, plain);
                String s = "Continue repeats the test that was interrupted.";
                GlowBench.words(c, Old.list(s), width / 2f - c.width(s) / 2f, height / 2f - 12, .75f, plain);
                break;
            }
            case RESULT: {
                boolean tall = height >= 270;
                float w = Math.min(width - 24, 420), a = width / 2f - w / 2, head = tall ? 38 : 20, room = height - 58 - 10 - head;
                int n = result.rows.size(), columns = 2;
                float below = ((result.facts.size() + columns - 1) / columns) * 11 + 18, h = Old.clamp((room - 11 - below) / n, 12, 28);
                if (tall) GlowBench.title(c, "Benchmark Result", width / 2f, 9, 1.5f, plain);
                GlowBench.words(c, Old.list(result.line), width / 2f - c.width(result.line) / 2f, head - 14, tall ? .55f : .9f, plain);
                GlowBench.head(c, a, head, w, 1, plain);
                GlowBench.rows(c, result.rows, a, head + 11, w, h, 1, plain);
                float y = head + 11 + n * h + 6;
                GlowBench.facts(c, result.facts, a, y, w, columns, 1, plain);
                if (note != null) {
                    List<String> s = GlowBench.lines(c, note, Math.min(width - 24, 420));
                    for (int i = 0; i < s.size(); i++) GlowBench.words(c, Old.list(s.get(i)), width / 2f - c.width(s.get(i)) / 2f, height - 64 - 10 * (s.size() - 1 - i), .95f, plain);
                }
                break;
            }
            case SEND: {
                int y = top();
                GlowBench.title(c, owner() ? Words.SEND : Words.GET, width / 2f, y - 14, 1.5f, plain);
                float at = y + 12;
                for (String s : sendWords()) at += GlowBench.words(c, GlowBench.lines(c, s, WIDTH), x, at, .85f, plain) + 6;
                write(c, (int) x, plain);
                if (note != null || !agreed()) GlowBench.words(c, GlowBench.lines(c, note != null ? note : Words.SMALL, WIDTH), x, height - 27 - 25 - 2 - small(), note != null ? .95f : .6f, plain);
                break;
            }
        }
    }
}
