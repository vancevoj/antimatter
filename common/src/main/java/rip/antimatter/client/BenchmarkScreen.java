package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.bench.Bench;
import rip.antimatter.bench.Result;
import rip.antimatter.bench.Shot;
import rip.antimatter.bench.Upload;
import rip.antimatter.bench.Words;
import rip.antimatter.capes.CapeOwner;
import rip.antimatter.capes.CapeScreen;
import rip.antimatter.core.Config;
import rip.antimatter.early.Glow;
import rip.antimatter.early.GlowBench;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

/** The pages of the benchmark: before a run, a pause in it, its result, and once, before the first report is sent, what is in it. */
public final class BenchmarkScreen extends Screen implements GlowUi.Room {
    private enum Page { START, PAUSED, RESULT, SEND }

    private static final int WIDTH = 310;
    private static boolean shaders;
    private final Page page;
    private final Screen parent;
    private final Result result;
    private String note;
    private Button main, second, third;
    private CompletableFuture<Void> fetching;
    private CompletableFuture<String> picture;
    private CompletableFuture<Upload.Reply> sending;
    /** The result that was sent last and what came back, for as long as the game runs. */
    private static Result sent;
    private static Upload.Reply reply;
    private boolean started;

    private BenchmarkScreen(Page page, Screen parent, Result result, String note) {
        super(Component.literal(Say.t(switch (page) {
            case START -> "Benchmark";
            case PAUSED -> "Benchmark Paused";
            case RESULT -> "Benchmark Result";
            case SEND -> owner() ? Words.SEND : Words.GET;
        })));
        this.page = page;
        this.parent = parent;
        this.result = result;
        this.note = note == null && page == Page.RESULT ? result.note : note;
    }

    /** {@code note}: a sentence about a run that ended early, or null. */
    public static BenchmarkScreen start(Screen parent, String note) {
        return new BenchmarkScreen(Page.START, parent, null, note);
    }

    public static BenchmarkScreen paused() {
        return new BenchmarkScreen(Page.PAUSED, null, null, null);
    }

    public static BenchmarkScreen result(Result r) {
        return new BenchmarkScreen(Page.RESULT, new TitleScreen(), r, null);
    }

    private Button button(String words, int x, int y, int w, Runnable does) {
        return addRenderableWidget(Button.builder(Component.literal(Say.t(words)), b -> does.run()).bounds(x, y, w, 20).build());
    }

    @Override
    protected void init() {
        int x = width / 2 - WIDTH / 2, half = WIDTH / 2 - 5, foot = height - 27;
        switch (page) {
            case START -> {
                int y = below();
                if (!Bench.shadersUsable()) shaders = false;
                second = button("Shaders: " + (shaders ? "ON" : "OFF"), x, y, WIDTH, () -> {
                    shaders = !shaders;
                    rebuildWidgets();
                });
                boolean quiet = fetching == null && !started, last = Bench.last() != null;
                int w = last ? (WIDTH - 10) / 3 : half;
                main = button("Start", x, foot, w, this::begin);
                if (last) button("Last Result", x + w + 5, foot, w, () -> minecraft.setScreen(new BenchmarkScreen(Page.RESULT, this, Bench.last(), null))).active = quiet;
                third = button(quiet ? "Back" : "Cancel", x + WIDTH - w, foot, w, this::onClose);
                second.active = Bench.shadersUsable() && quiet;
                main.active = quiet;
            }
            case PAUSED -> {
                main = button("Continue", x, height / 2 + 16, half, Bench::go);
                button("Stop", x + half + 10, height / 2 + 16, half, Bench::stop);
            }
            case RESULT -> {
                int third3 = (WIDTH - 10) / 3;
                main = button("Copy Screenshot", x, foot - 25, third3 + 4, () -> picture(Shot.copy(result)));
                second = button("Save", x + third3 + 9, foot - 25, third3 - 26, () -> picture(Shot.save(result)));
                third = button(gift() ? Words.MINE : owner() ? Words.SEND : Words.GET, x + 2 * third3 - 12, foot - 25, WIDTH - 2 * third3 + 12, this::next);
                third.active = result.sendable() && sending == null && (gift() || !arrived());
                button("Run Again", x, foot, half, () -> minecraft.setScreen(start(parent, null)));
                button("Done", x + half + 10, foot, half, this::onClose);
                main.active = second.active = picture == null;
            }
            case SEND -> {
                int y = top() + 12 + sendText() + 2;
                addRenderableWidget(ClientScreens.area(font, x, y, WIDTH, rip.antimatter.plain.Old.clamp(foot - 25 - 14 - small() - y, 30, 84), Words.FEEDBACK_HINT, Words.FEEDBACK_MOST, result.feedback, s -> result.feedback = s));
                main = button(Config.benchAgreed ? Words.SEND_NOW : Words.AGREE, x, foot - 25, WIDTH, this::agree);
                second = button(Words.READ, x, foot, half, this::read);
                button(Words.BACK, x + half + 10, foot, half, this::onClose);
            }
        }
    }

    private int top() {
        return Math.max(24, height / 2 - 108);
    }

    private String intro() {
        return "Measures your frame rate in a new world that is deleted afterwards. Your worlds and settings stay as they are."
                + (minecraft.level == null ? "" : minecraft.getSingleplayerServer() == null ? " You leave the server first." : " Your world is closed first and opened again at the end.");
    }

    /** Where the switch stands: below the words. */
    private int below() {
        return top() + 24 + 10 * GlowBench.lines(font::width, intro(), WIDTH).size();
    }

    /** What stands above the field for the feedback. What a report holds only until it has been agreed to. */
    private static List<String> sendWords() {
        String[] about = owner() ? Words.SEND_TEXT : Words.GET_TEXT;
        return Config.benchAgreed ? List.of(about[0], Words.FEEDBACK) : List.of(about[0], about[1], Words.FEEDBACK);
    }

    /** The height of the small line above the buttons. */
    private int small() {
        return note == null && Config.benchAgreed ? 0 : 10 * GlowBench.lines(font::width, note != null ? note : Words.SMALL, WIDTH).size();
    }

    private int sendText() {
        return sendWords().stream().mapToInt(s -> 10 * GlowBench.lines(font::width, s, WIDTH).size() + 6).sum();
    }

    private void begin() {
        note = null;
        if (shaders) fetching = Bench.fetch();
        else run();
        rebuildWidgets();
    }

    private void run() {
        started = true;
        Bench.start(shaders);
    }

    private void picture(CompletableFuture<String> made) {
        picture = made;
        note = "Drawing the picture";
        rebuildWidgets();
    }

    private static boolean owner() {
        return CapeOwner.has(net.minecraft.client.Minecraft.getInstance().getUser().getProfileId());
    }

    private boolean arrived() {
        return sent == result && reply != null && reply.kind() == Upload.Kind.ARRIVED;
    }

    /** This result has brought a cape that nobody has fetched yet. */
    private boolean gift() {
        return arrived() && reply.claim() != null && !owner();
    }

    private void next() {
        if (gift()) minecraft.setScreen(CapeScreen.afterReport(this, reply.claim()));
        else minecraft.setScreen(new BenchmarkScreen(Page.SEND, this, result, null));
    }

    private void agree() {
        if (!Config.benchAgreed) {
            Config.benchAgreed = true;
            Config.set("bench.agreed", "true");
        }
        minecraft.setScreen(parent);
        if (parent instanceof BenchmarkScreen back) back.send();
    }

    private void send() {
        note = Words.SENDING;
        sending = Upload.send(result.report());
        rebuildWidgets();
    }

    private void read() {
        try {
            rip.antimatter.bench.BenchGame.read(Shot.report(result));
        } catch (java.io.IOException | RuntimeException e) {
            note = "The report could not be opened, it is in .antimatter/benchmark in the game folder.";
        }
    }

    @Override
    public void tick() {
        if (fetching != null && fetching.isDone()) {
            boolean here = !fetching.isCompletedExceptionally();
            fetching = null;
            if (here) run();
            else note = "The shader pack could not be downloaded, check your connection and try again.";
            rebuildWidgets();
        }
        if (picture != null && picture.isDone()) {
            note = picture.getNow("");
            picture = null;
            rebuildWidgets();
        }
        if (sending != null && sending.isDone()) {
            reply = sending.getNow(null);
            sent = result;
            sending = null;
            note = Words.about(reply, owner());
            rebuildWidgets();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public void onClose() {
        if (page == Page.PAUSED) {
            Bench.stop();   // Escape a second time
            return;
        }
        if (started) {
            Bench.stop();
            return;
        }
        if (fetching != null) {
            fetching = null;
            rebuildWidgets();
            return;
        }
        // the world the player was in before a run is opened again as soon as they are done here
        if (minecraft.level == null && !(parent instanceof BenchmarkScreen) && Bench.back(minecraft)) return;
        minecraft.setScreen(parent);
    }

    private String about() {
        String what = "This takes about " + Bench.minutes(shaders) + " minutes." + (shaders ? " The pack is Sildur's Vibrant Shaders Medium, it is downloaded from Modrinth when you press Start (0.3 MB)." : "");
        String time = "";
        if (!Bench.shadersThere()) time += "\nTests with shaders need Antimatter Shaders.";
        else if (!Bench.shadersUsable()) time += "\nAntimatter Shaders cannot draw next to another mod that draws the world.";
        return what + time;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        boolean plain = !GlowUi.on(this);
        Glow.Canvas c = GlowUi.pen(g, 0);
        draw(c, plain);
        g.flush();
    }

    private void draw(Glow.Canvas c, boolean plain) {
        float x = width / 2f - WIDTH / 2f;
        switch (page) {
            case START -> {
                int y = top();
                GlowBench.title(c, "Benchmark", width / 2f, y - 14, 1.5f, plain);
                GlowBench.words(c, GlowBench.lines(c, intro(), WIDTH), x, y + 12, .75f, plain);
                var tests = Bench.about(shaders);
                float list = below() + 30, at = list + GlowBench.tests(c, tests, x, list, WIDTH, height < 260 ? 13 : 17, plain) + 7;
                if (fetching != null || started) {
                    GlowBench.words(c, List.of(started ? "Opening the world" : "Downloading the shader pack"), x, at, .95f, plain);
                    GlowBench.busy(c, x, at + 12, WIDTH, -1, plain);
                } else GlowBench.words(c, GlowBench.lines(c, note != null ? note : about(), WIDTH), x, at, note != null ? .95f : .6f, plain);
            }
            case PAUSED -> {
                GlowBench.title(c, "Benchmark Paused", width / 2f, height / 2f - 40, 1.5f, plain);
                String s = "Continue repeats the test that was interrupted.";
                GlowBench.words(c, List.of(s), width / 2f - c.width(s) / 2f, height / 2f - 12, .75f, plain);
            }
            case RESULT -> {
                boolean tall = height >= 270;
                float w = Math.min(width - 24, 420), a = width / 2f - w / 2, head = tall ? 38 : 20, room = height - 58 - 10 - head;
                int n = result.rows.size(), columns = 2;
                float below = rip.antimatter.plain.Old.ceilDiv(result.facts.size(), columns) * 11 + 18, h = rip.antimatter.plain.Old.clamp((room - 11 - below) / n, 12, 28);
                if (tall) GlowBench.title(c, "Benchmark Result", width / 2f, 9, 1.5f, plain);
                GlowBench.words(c, List.of(result.line), width / 2f - c.width(result.line) / 2f, head - 14, tall ? .55f : .9f, plain);
                GlowBench.head(c, a, head, w, 1, plain);
                GlowBench.rows(c, result.rows, a, head + 11, w, h, 1, plain);
                float y = head + 11 + n * h + 6;
                GlowBench.facts(c, result.facts, a, y, w, columns, 1, plain);
                if (note != null) {
                    List<String> s = GlowBench.lines(c, note, Math.min(width - 24, 420));
                    for (int i = 0; i < s.size(); i++) GlowBench.words(c, List.of(s.get(i)), width / 2f - c.width(s.get(i)) / 2f, height - 64 - 10 * (s.size() - 1 - i), .95f, plain);
                }
            }
            case SEND -> {
                int y = top();
                GlowBench.title(c, owner() ? Words.SEND : Words.GET, width / 2f, y - 14, 1.5f, plain);
                float at = y + 12;
                for (String s : sendWords()) at += GlowBench.words(c, GlowBench.lines(c, s, WIDTH), x, at, .85f, plain) + 6;
                if (note != null || !Config.benchAgreed) GlowBench.words(c, GlowBench.lines(c, note != null ? note : Words.SMALL, WIDTH), x, height - 27 - 25 - 2 - small(), note != null ? .95f : .6f, plain);
            }
        }
    }
}
