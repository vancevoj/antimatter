package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.early.Goal;
import rip.antimatter.early.VideoPages;
import rip.antimatter.early.VideoTabs;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.ResettableOptionWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.layouts.SpacerElement;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Video Settings as pages with a search field. The game's own screen fills the list first; its controls are kept and
 * shown again in our order, so every option of the game stays there, with its own tooltip and behavior. An option this
 * class does not know is shown on every page.
 */
public final class VideoList extends OptionsList {
    private final Options options;
    private final OptionsSubScreen parent;
    private final SettingsScreen controls;
    /** The game's controls in the order it adds them. */
    private final Map<OptionInstance<?>, AbstractWidget> vanilla = new LinkedHashMap<>();
    /** The game's options by their place in {@link VideoPages}. */
    private final Map<String, OptionInstance<?>> known = new HashMap<>();
    /** Waits for its neighbour. */
    private AbstractWidget left;
    private LockButton leftLock;
    /** The settings Best Graphics adjusts now: each has a lock behind it. They outlive the rows, so that one can be seen closing. */
    private java.util.Set<String> lockable = java.util.Set.of();
    private final Map<String, LockButton> locks = new HashMap<>();
    /** Controls shown now whose pending slider values have to be applied before they go. */
    private final List<AbstractWidget> shown = new ArrayList<>();
    private final EditBox search;
    private final Button clear;
    private final StringWidget heading;
    private final Component title;
    private final List<Button> tabs = new ArrayList<>();
    private final double[] scroll = new double[VideoTabs.NAMES.size()];
    private boolean filtering, collecting = true;
    private int selected;

    public VideoList(Minecraft mc, int width, OptionsSubScreen parent, LinearLayout header) {
        super(mc, width, parent);
        this.parent = parent;
        options = mc.options;
        controls = new SettingsScreen(this, parent, options);
        title = parent.getTitle();
        LinearLayout top = header.addChild(LinearLayout.horizontal().spacing(5));
        heading = top.addChild(new GlowTitle(108, 18, title, mc.font));
        search = top.addChild(new EditBox(mc.font, 0, 0, 174, 18, Component.literal(Say.t("Search video settings"))));
        search.setHint(Component.literal(Say.t("Search all settings...")).withStyle(ChatFormatting.GRAY));
        search.setMaxLength(70);
        clear = top.addChild(Button.builder(Component.literal("x"), b -> search.setValue("")).size(18, 18).createNarration(s -> Component.literal(Say.t("Clear search"))).build());
        clear.active = false;
        LinearLayout bar = header.addChild(LinearLayout.horizontal());
        for (String label : VideoTabs.NAMES) {
            int page = tabs.size();
            if (page == VideoPages.ADVANCED) bar.addChild(SpacerElement.width(VideoTabs.GAP));
            tabs.add(bar.addChild(new SettingsTab(label, VideoTabs.WIDTHS.get(page), () -> show(page))));
        }
    }

    // ---- the game fills the list

    @Override
    public void addSmall(OptionInstance<?>... input) {
        if (!collecting) {
            super.addSmall(input);
            return;
        }
        for (OptionInstance<?> o : input) vanilla.put(o, o.createButton(options));
    }

    @Override
    public void addBig(OptionInstance<?> option) {
        if (!collecting) {
            super.addBig(option);
            return;
        }
        vanilla.put(option, option.createButton(options, 0, 0, 310));
    }

    @Override
    public void addHeader(Component text) {
        if (!collecting) super.addHeader(text);
    }

    public void finish() {
        collecting = false;
        // Kept on other screens by the game; players look for them here too.
        for (OptionInstance<?> o : List.of(options.bobView(), options.fovEffectScale(), options.screenEffectScale(), options.glintStrength(), options.glintSpeed())) {
            vanilla.computeIfAbsent(o, x -> x.createButton(options));
        }
        search.setResponder(text -> {
            if (!filtering) scroll[selected] = scrollAmount();
            filtering = !text.isBlank();
            clear.active = !text.isEmpty();
            repopulate(filtering ? 0 : scroll[selected]);
        });
        known.putAll(Map.of("renderDistance", options.renderDistance(), "simulationDistance", options.simulationDistance(), "maxFps", options.framerateLimit(), "enableVsync", options.enableVsync(),
                "inactivityFpsLimit", options.inactivityFpsLimit(), "gamma", options.gamma(), "guiScale", options.guiScale(), "preferredGraphicsBackend", options.preferredGraphicsBackend(),
                "fullscreen", options.fullscreen(), "exclusiveFullscreen", options.exclusiveFullscreen()));
        known.putAll(Map.of("preferDXGIPresent", options.preferDXGIPresent(), "macFullscreenMenuVisibility", options.macFullscreenMenuVisibility(), "graphicsPreset", options.graphicsPreset(),
                "renderClouds", options.cloudStatus(), "cloudRange", options.cloudRange(), "particles", options.particles(), "weatherRadius", options.weatherRadius(), "ao", options.ambientOcclusion(),
                "entityShadows", options.entityShadows(), "cutoutLeaves", options.cutoutLeaves()));
        known.putAll(Map.of("entityDistanceScaling", options.entityDistanceScaling(), "improvedFog", options.improvedFog(), "improvedTransparency", options.improvedTransparency(),
                "textureFiltering", options.textureFiltering(), "maxAnisotropyBit", options.maxAnisotropyBit(), "mipmapLevels", options.mipmapLevels(), "biomeBlendRadius", options.biomeBlendRadius(),
                "bobView", options.bobView(), "fovEffectScale", options.fovEffectScale(), "screenEffectScale", options.screenEffectScale()));
        known.putAll(Map.of("vignette", options.vignette(), "glintStrength", options.glintStrength(), "glintSpeed", options.glintSpeed(), "menuBackgroundBlurriness", options.menuBackgroundBlurriness(),
                "chunkSectionFadeInTime", options.chunkSectionFadeInTime(), "attackIndicator", options.attackIndicator(), "showAutosaveIndicator", options.showAutosaveIndicator(),
                "prioritizeChunkUpdates", options.prioritizeChunkUpdates()));
        for (var o : vanilla.keySet()) if (key(o).equals("options.fullscreen.exclusive.mode")) known.put("resolution", o);
        known.keySet().removeIf(k -> !VideoPages.has(k)); // whatever has no page here is shown on all of them
        repopulate(0);
    }

    // ---- pages

    /** What is shown now, for the same page after the window changed its size. */
    public VideoTabs.View view() {
        return new VideoTabs.View(selected, search.getValue(), controls.groups(), scrollAmount(), search.isFocused());
    }

    public void restore(VideoTabs.View view) {
        selected = view.tab();
        controls.expand(view.groups());
        if (view.query().isEmpty()) repopulate(view.scroll());
        else {
            search.setValue(view.query());
            setScrollAmount(view.scroll());
        }
        if (view.focus()) parent.setFocused(search);
    }

    private void show(int page) {
        if (!filtering) scroll[selected] = scrollAmount();
        selected = page;
        if (!search.getValue().isEmpty()) search.setValue("");
        else repopulate(scroll[page]);
    }

    void repopulate(double offset) {
        applyUnsavedChanges();
        setFocused(null);
        fill();
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).active = filtering || i != selected;
        refresh();
        setScrollAmount(offset);
    }

    private void fill() {
        clearEntries();
        shown.clear();
        controls.begin();
        lockable = Goals.lockable(minecraft);
        if (filtering) {
            String query = search.getValue().strip().toLowerCase(Locale.ROOT);
            for (int i = 0; i < VideoTabs.NAMES.size(); i++) page(i, query);
            for (var e : unplaced()) if ((e.getValue().getMessage().getString() + " " + e.getKey().caption.getString() + " " + key(e.getKey())).toLowerCase(Locale.ROOT).contains(query)) put(e.getValue());
            finishRow();
            if (children().isEmpty()) addSmall(new StringWidget(310, 20, Component.literal(Say.t("No matching settings")), minecraft.font), null);
            return;
        }
        page(selected, "");
        for (var e : unplaced()) put(e.getValue());
        finishRow();
    }

    /** Options of the game, or of a mod in its list, that have no place on our pages: they are shown on every page. */
    private List<Map.Entry<OptionInstance<?>, AbstractWidget>> unplaced() {
        return vanilla.entrySet().stream().filter(e -> !known.containsValue(e.getKey())).toList();
    }

    /**
     * One page, or with a search what is found on it, below the name of the page. The menu before the game builds its own the same way (early/NavVideo).
     */
    private void page(int page, String query) {
        boolean all = query.isEmpty();
        String heading = all ? null : VideoTabs.NAMES.get(page);
        for (String key : VideoPages.page(page)) {
            if (key.equals("-")) {
                if (all) finishRow();
                continue;
            }
            if (key.startsWith("#")) {
                if (all) heading = key.substring(1);
                continue;
            }
            AbstractWidget w = null;
            List<AbstractWidget> more = List.of();
            if (key.equals(VideoPages.GOAL)) {
                if (!all && !Goal.matches(query)) continue;
            } else if (key.equals(VideoPages.GROUPS)) {
                more = all ? more : controls.found(query);
                if (!all && more.isEmpty()) continue;
            } else {
                w = control(key);
                if (w == null || !all && !names(key, w).toLowerCase(Locale.ROOT).contains(query)) continue;
            }
            if (heading != null) {
                finishRow();
                if (!all || VideoPages.heading(page, low())) heading(heading);
                heading = null;
            }
            if (w != null) put(w, key);
            else if (key.equals(VideoPages.GOAL)) goal();
            else if (all) controls.groupRows();
            else more.forEach(this::put);
        }
        finishRow();
    }

    private void put(AbstractWidget w) {
        put(w, "");
    }

    /** Two in a row, a wide one in a row of its own. What Best Graphics adjusts makes room for its lock. */
    private void put(AbstractWidget w, String key) {
        shown.add(w);
        if (w.getWidth() > 150) {
            finishRow();
            addSmall(w, null);
            return;
        }
        LockButton lock = lockable.contains(key) ? locks.computeIfAbsent(key, k -> new LockButton(k, () -> lock(k))) : null;
        if (lock != null) lock.behind(w, left == null ? 0 : 1);
        if (lock != null || w.getWidth() == Goal.LOCKED) w.setWidth(lock != null ? Goal.LOCKED : 150);
        if (left == null) {
            left = w;
            leftLock = lock;
        } else {
            row(w, lock);
        }
    }

    private void finishRow() {
        if (left != null) row(null, null);
    }

    private void row(AbstractWidget right, LockButton lock) {
        List<AbstractWidget> all = new ArrayList<>();
        all.add(left);
        if (right != null) all.add(right);
        if (leftLock != null) all.add(leftLock);
        if (lock != null) all.add(lock);
        if (leftLock == null && lock == null) addSmall(left, right);
        else addEntry(new Entry(all.stream().map(OptionInstanceWidget::new).toList(), parent));
        left = null;
        leftLock = null;
    }

    /** A click on a lock. What changes with it is shown at once. */
    private void lock(String key) {
        applyUnsavedChanges();
        boolean keyboard = minecraft.getLastInputType().isKeyboard();
        Goals.lock(minecraft, key, !Goals.locked(key));
        shown.clear();   // their sliders still show what was
        OptionInstance<?> option = known.get(key);
        if (option != null) vanilla.put(option, option.createButton(options));
        repopulate(scrollAmount());
        if (keyboard) for (var row : children()) if (row.children().contains(locks.get(key))) {
            setFocused(row);
            row.setFocused(locks.get(key));
            locks.get(key).setFocused(true);
        }
    }

    private AbstractWidget control(String key) {
        OptionInstance<?> option = known.get(key);
        if (option == null) return controls.control(key);
        AbstractWidget w = vanilla.get(option);
        String simple = VideoPages.help(key);
        if (w != null && simple != null && !GlowUi.on()) {   // with the theme, GlowUi does it
            w.setTooltip(Tooltip.create(Component.literal(Say.t(simple))));
            w.setTooltipDelay(Duration.ofMillis(420));
        }
        return w;
    }

    private String names(String key, AbstractWidget w) {
        OptionInstance<?> option = known.get(key);
        return VideoPages.words(key) + " " + w.getMessage().getString() + (option == null ? "" : " " + option.caption.getString() + " " + key(option));
    }

    private static String key(OptionInstance<?> option) {
        return option.caption.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    /** Rows stand closer in a low window. */
    boolean low() {
        return VideoTabs.low(getHeight());
    }

    int rowHeight() {
        return VideoTabs.row(getHeight());
    }

    @Override
    protected int addEntry(AbstractEntry entry) {
        return addEntry(entry, rowHeight());
    }

    boolean searching() {
        return filtering;
    }

    /** At the very top: what all of it aims for. */
    private void goal() {
        for (List<AbstractWidget> row : GoalRow.rows(this, this::applyUnsavedChanges, () -> VideoValues.reopen(minecraft, parent))) addEntry(new Entry(row.stream().map(OptionInstanceWidget::new).toList(), parent));
    }

    private void heading(String text) {
        addSmall(new SectionHeading(text), null);
    }

    // ---- what the game's screen asks of its list

    @Override
    public void applyUnsavedChanges() {
        super.applyUnsavedChanges();
        for (AbstractWidget field : List.copyOf(shown)) if (field instanceof OptionInstance.OptionInstanceSliderButton<?> slider) slider.applyUnsavedValue();
    }

    @Override
    public AbstractWidget findOption(OptionInstance<?> option) {
        AbstractWidget widget = vanilla.get(option);
        return widget != null ? widget : super.findOption(option);
    }

    /** A graphics preset changes many options at once: their controls follow on every page. */
    @Override
    public void resetOption(OptionInstance<?> option) {
        if (vanilla.get(option) instanceof ResettableOptionWidget w) w.resetValue();
        else super.resetOption(option);
    }

    /** Twenty times a second: values also change on the number screen, by command or by the game itself. */
    public void refresh() {
        controls.refresh();
        heading.setMessage(controls.pending() || options.isRestartRequiredToApplyVideoSettings() ? Component.literal(Say.t("* Restart to apply")) : title);
        heading.setWidth(108); // a new text brings its own width, and the row would move
    }
}
