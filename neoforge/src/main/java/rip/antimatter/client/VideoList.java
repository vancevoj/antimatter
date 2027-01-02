package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.early.Goal;
import rip.antimatter.early.VideoPages;
import rip.antimatter.early.VideoTabs;
import net.minecraft.ChatFormatting;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.layouts.SpacerElement;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.IdentityHashMap;
import java.util.Map;

/** Keep the actual vanilla widgets, including the monitor-specific resolution slider.
 * Only the visible rows change. Unrecognized rows from mods stay available on all tabs. */
public final class VideoList extends OptionsList {
    private final Options options;
    private final OptionsSubScreen parent;
    /** The game's options by their place in {@link VideoPages}. */
    private final Map<String, OptionInstance<?>> known = new HashMap<>();
    /** Rows as the game made them. Their widgets stand on our pages; the rows themselves are never shown. */
    private final List<Entry> placed = new ArrayList<>();
    private final SettingsScreen controls;
    private final Map<OptionInstance<?>, AbstractWidget> vanilla = new IdentityHashMap<>();
    private final List<Entry> visible = new ArrayList<>();
    // Widgets added without a native option binding still need their pending slider values applied.
    private final List<AbstractWidget> manual = new ArrayList<>();
    private final EditBox search;
    private final Button clear;
    private final StringWidget heading;
    private final Component title;
    private boolean filtering;
    private GraphicsStatus lastGraphics;
    private boolean generation;
    private final List<Button> tabs = new ArrayList<>();
    private final double[] scroll = new double[VideoTabs.NAMES.size()];
    private final List<Entry> original = new ArrayList<>();
    /** Waits for its neighbour. */
    private AbstractWidget left;
    private LockButton leftLock;
    /** The settings Best Graphics adjusts now: each has a lock behind it. They outlive the rows, so that one can be seen closing. */
    private java.util.Set<String> lockable = java.util.Set.of();
    private final Map<String, LockButton> locks = new HashMap<>();
    private int selected;
    private boolean low;
    private int rows;
    private boolean collecting = true;

    public VideoList(Minecraft mc, int width, OptionsSubScreen parent, LinearLayout header) {
        super(mc, width, parent);
        this.parent = parent;
        options = mc.options;
        controls = new SettingsScreen(this, parent, options);
        title = parent.getTitle();
        known.putAll(Map.of("renderDistance", options.renderDistance(), "simulationDistance", options.simulationDistance(), "maxFps", options.framerateLimit(), "enableVsync", options.enableVsync(),
                "gamma", options.gamma(), "fullscreen", options.fullscreen(), "guiScale", options.guiScale()));
        known.putAll(Map.of("graphicsMode", options.graphicsMode(), "renderClouds", options.cloudStatus(), "ao", options.ambientOcclusion(), "entityShadows", options.entityShadows(),
                "mipmapLevels", options.mipmapLevels(), "particles", options.particles(), "entityDistanceScaling", options.entityDistanceScaling(),
                "prioritizeChunkUpdates", options.prioritizeChunkUpdates(), "biomeBlendRadius", options.biomeBlendRadius()));
        known.putAll(Map.of("bobView", options.bobView(), "fovEffectScale", options.fovEffectScale(), "screenEffectScale", options.screenEffectScale(), "glintStrength", options.glintStrength(),
                "glintSpeed", options.glintSpeed(), "menuBackgroundBlurriness", options.menuBackgroundBlurriness(), "attackIndicator", options.attackIndicator(), "showAutosaveIndicator", options.showAutosaveIndicator()));
        LinearLayout top = header.addChild(LinearLayout.horizontal().spacing(5));
        heading = top.addChild(new GlowTitle(108, 18, title, mc.font));
        search = top.addChild(new EditBox(mc.font, 0, 0, 174, 18, Component.literal(Say.t("Search video settings"))));
        search.setHint(Component.literal(Say.t("Search all settings...")).withStyle(ChatFormatting.GRAY));
        search.setMaxLength(70);
        clear = top.addChild(Button.builder(Component.literal("x"), b -> search.setValue(""))
                .size(18, 18).createNarration(s -> Component.literal(Say.t("Clear search"))).build());
        clear.active = false;
        LinearLayout bar = header.addChild(LinearLayout.horizontal());
        for (String label : VideoTabs.NAMES) {
            int page = tabs.size();
            if (page == VideoPages.ADVANCED) bar.addChild(SpacerElement.width(VideoTabs.GAP));
            tabs.add(bar.addChild(new SettingsTab(label, VideoTabs.WIDTHS.get(page), () -> show(page))));
        }
    }

    @Override
    public void addSmall(OptionInstance<?>... input) {
        // Only regroup the game's array. Keep extra options, even in a modified array.
        var remaining = new ArrayList<>(Arrays.asList(input));
        if (!remaining.contains(options.renderDistance()) || !remaining.contains(options.guiScale())) {
            super.addSmall(input);
            return;
        }
        int first = children().size();
        super.addSmall(remaining.stream().filter(known::containsValue).toArray(OptionInstance<?>[]::new));
        placed.addAll(children().subList(first, children().size()));
        remaining.removeIf(known::containsValue);
        if (!remaining.isEmpty()) super.addSmall(remaining.toArray(OptionInstance<?>[]::new));
        for (var option : input) remember(option);
    }

    @Override
    public void addBig(OptionInstance<?> option) {
        super.addBig(option);
        if (!collecting) return;
        remember(option);
        if (key(option).equals("options.fullscreen.resolution")) known.put("resolution", option);
        if (known.containsValue(option)) placed.add(children().getLast());
    }

    private void remember(OptionInstance<?> option) {
        var widget = super.findOption(option);
        if (widget != null) vanilla.put(option, widget);
    }

    public void finish() {
        collecting = false;
        original.addAll(children());
        // Keep the recording native. The live screen reuses these widgets in new pairs.
        visible.addAll(placed);
        if (vanilla.get(options.biomeBlendRadius()) instanceof AbstractWidget biome) biome.setWidth(150);
        search.setResponder(text -> {
            if (!filtering) scroll[selected] = getScrollAmount();
            filtering = !text.isBlank();
            clear.active = !text.isEmpty();
            repopulate(filtering ? 0 : scroll[selected]);
        });
        repopulate(0);
    }

    public void restore(VideoTabs.View view) {
        selected = view.tab();
        controls.expand(view.groups());
        if (view.query().isEmpty()) repopulate(view.scroll());
        else {
            search.setValue(view.query());
            setScrollAmount(view.scroll());
        }
        if (view.focus() && minecraft.screen != null) minecraft.screen.setFocused(search);
    }

    public void openTuning(String key) {
        for (var setting : rip.antimatter.core.Config.tuning()) {
            if (key.equals(setting.key())) {
                controls.edit(setting);
                refresh();
                break;
            }
        }
    }

    private void show(int page) {
        if (!filtering) scroll[selected] = getScrollAmount();
        selected = page;
        if (!search.getValue().isEmpty()) search.setValue("");
        else repopulate(scroll[page]);
    }

    void repopulate(double offset) {
        applyUnsavedChanges();
        low = VideoTabs.low(getHeight());
        ((Rows) (Object) this).antimatter$rowHeight(rows = rowHeight());
        setFocused(null);
        setSelected(null);
        children().removeAll(visible);
        visible.clear();
        manual.clear();
        syncGraphicsMode();
        controls.begin();
        lockable = Goals.lockable(minecraft);
        // Keep rows added by other mods. Only rebuild our own portion of the list.
        int first = children().size();
        if (filtering) {
            String query = search.getValue().strip().toLowerCase(Locale.ROOT);
            for (int i = 0; i < VideoTabs.NAMES.size(); i++) page(i, query);
            if (children().size() == first) {
                addSmall(new StringWidget(310, 20, Component.literal(Say.t("No matching settings")), minecraft.font), null);
            }
        } else page(selected, "");
        visible.addAll(children().subList(first, children().size()));
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).active = filtering || i != selected;
        refresh();
        setScrollAmount(offset);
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
        manual.add(w);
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
        else addEntry(Entry.big(all, parent));
        left = null;
        leftLock = null;
    }

    /** A click on a lock. What changes with it is shown at once. */
    private void lock(String key) {
        applyUnsavedChanges();
        boolean keyboard = minecraft.getLastInputType().isKeyboard();
        Goals.lock(minecraft, key, !Goals.locked(key));
        manual.clear();   // their sliders still show what was
        OptionInstance<?> option = known.get(key);
        if (option != null) vanilla.put(option, option.createButton(options, 0, 0, 150));
        repopulate(getScrollAmount());
        if (keyboard) for (Entry row : children()) if (row.children().contains(locks.get(key))) {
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

    /** What {@link rip.antimatter.mixin.settings.GlowListMixin} adds to the game's lists. */
    public interface Rows {
        void antimatter$rowHeight(int height);
    }

    /** Rows stand closer in a low window. */
    boolean low() {
        return low;
    }

    int rowHeight() {
        return VideoTabs.row(getHeight());
    }

    boolean searching() {
        return filtering;
    }

    /** The presets. */
    private void goal() {
        for (List<AbstractWidget> row : GoalRow.rows(this, this::applyUnsavedChanges, () -> VideoValues.reopen(minecraft, parent))) addEntry(Entry.big(row, parent));
    }

    private void heading(String text) {
        addSmall(new SectionHeading(text), null);
    }

    @Override
    public void applyUnsavedChanges() {
        super.applyUnsavedChanges();
        for (AbstractWidget field : manual) {
            if (field instanceof OptionInstance.OptionInstanceSliderButton<?> slider) slider.applyUnsavedValue();
        }
    }

    public void checkLiveOptions() {
        if (lastGraphics != options.graphicsMode().get()) {
            repopulate(getScrollAmount());
        } else if (generation != controls.livePending()) {
            refresh();
        }
    }

    // An external change bypasses the native button. Update its label without firing a click.
    @SuppressWarnings("unchecked")
    private void syncGraphicsMode() {
        GraphicsStatus mode = options.graphicsMode().get();
        if (mode != lastGraphics && vanilla.get(options.graphicsMode()) instanceof CycleButton<?> selector) {
            ((CycleButton<GraphicsStatus>) selector).setValue(mode);
        }
        lastGraphics = mode;
    }

    public void refresh() {
        if (!collecting && rows != rowHeight()) {   // the window has another size
            repopulate(getScrollAmount());
            return;
        }
        generation = controls.livePending();
        controls.refresh();
        boolean pending = controls.pending();
        heading.setMessage(pending ? Component.literal(Say.t("* Restart to apply")) : title);
    }

    /** Keep the native Ctrl + wheel shortcut and option lookup available on every tab. */
    @Override
    public AbstractWidget findOption(OptionInstance<?> option) {
        AbstractWidget widget = vanilla.get(option);
        return widget != null ? widget : super.findOption(option);
    }

    public List<? extends GuiEventListener> allRows() {
        return original.isEmpty() ? children() : original;
    }
}
