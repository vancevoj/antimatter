package ee.vance.antimatter.gui;

import ee.vance.antimatter.core.*;
import ee.vance.antimatter.shading.ShaderFile;
import ee.vance.antimatter.shading.Shaders;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.input.*;

import java.util.*;

/** Video Settings: the game's options and Antimatter's features on a few pages, with a search over all of them. */
public final class VideoSettings extends GuiScreen {
    private static final int MINT = 0x8FEBC4, TOP = 74, BOTTOM = 34, ROW = 25, WIDE = 310, HALF = 150;
    private static final String[] TABS = {"Display", "Graphics", "Advanced"};
    /** Page, heading, then the options. A feature stands on its own row. */
    private static final Object[][] PAGES = {
            {0, "Screen", GameSettings.Options.RENDER_DISTANCE, GameSettings.Options.FRAMERATE_LIMIT, GameSettings.Options.ENABLE_VSYNC, GameSettings.Options.USE_FULLSCREEN, GameSettings.Options.GAMMA, GameSettings.Options.GUI_SCALE},
            {0, "View", GameSettings.Options.VIEW_BOBBING, GameSettings.Options.ATTACK_INDICATOR},
            {1, "Quality", GameSettings.Options.GRAPHICS, GameSettings.Options.RENDER_CLOUDS, GameSettings.Options.AMBIENT_OCCLUSION, GameSettings.Options.ENTITY_SHADOWS, GameSettings.Options.PARTICLES, GameSettings.Options.MIPMAP_LEVELS},
            {1, "Shaders", "Pack", "Reload", "Quality"},
            {2, "Land", Feature.TERRAIN, Feature.WALK, Feature.FACES, Feature.MESHER, Feature.BUILDERS, Feature.UPLOADS, Feature.NEARBY, Feature.SORT},
            {2, "Mobs, items and effects", Feature.BATCH, Feature.MODELS, Feature.TEXT, Feature.ENTITY_CULL, Feature.PARTICLES, Feature.CLOUDS, Feature.ANIMATIONS},
            {2, "Frame", Feature.GL, Feature.DIRECT, Feature.PACING, Feature.ERRORS, Feature.GARBAGE},
            {2, "Other", GameSettings.Options.ANAGLYPH, Feature.SETTINGS},
    };
    private static int page;

    private final GuiScreen parent;
    private final List<Entry> entries = new ArrayList<Entry>();
    private GuiTextField search;
    private Presets presets;
    private GuiButton done;
    private String shaderNotice;
    private GuiButton held;
    private int scroll, content;
    private boolean bar, restart;

    private static final class Entry {
        String heading;
        GuiButton widget;
        String shader;
        Feature feature;
        int y;
    }

    public VideoSettings(GuiScreen parent) { this.parent = parent; }

    @Override public void initGui() {
        if (presets == null) presets = new Presets(mc, "1.12.2");
        shaderNotice = Shaders.installed() || Boolean.getBoolean("antimatter.safe") ? null
                : ShaderFile.notice(Config.directory(), "1.12.2");
        String text = search == null ? "" : search.getText();
        int left = width / 2 - WIDE / 2;
        search = new GuiTextField(0, fontRenderer, left + 113, 5, 175, 16);
        search.setMaxStringLength(40);
        search.setText(text);
        done = new GuiButton(2, left + (WIDE - 200) / 2, height - 27, 200, 20, I18n.format("gui.done"));
        Keyboard.enableRepeatEvents(true);
        fill();
    }

    @Override public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        presets.save();
        mc.gameSettings.saveOptions();
    }

    /** The rows of the page, or of everything the search finds. */
    private void fill() {
        entries.clear();
        String find = search.getText().trim().toLowerCase(Locale.ROOT);
        int left = width / 2 - WIDE / 2, y = 6;
        for (Object[] p : PAGES) {
            if (find.isEmpty() && (Integer) p[0] != page) continue;
            Entry h = new Entry();
            h.heading = (String) p[1];
            if (shaderNotice != null && "Shaders".equals(h.heading)) {
                if (shaderNotice.toLowerCase(Locale.ROOT).contains(find)) {
                    h.heading = shaderNotice;
                    h.y = y;
                    entries.add(h);
                    y += ROW;
                }
                continue;
            }
            int column = 0, before = y;
            boolean any = false;
            for (int i = 2; i < p.length; i++) {
                Entry e = new Entry();
                if (p[i] instanceof String) {
                    if (!Shaders.installed()) continue;
                    e.shader = (String) p[i];
                    boolean reload = "Reload".equals(e.shader);
                    boolean quality = "Quality".equals(e.shader);
                    if (quality && Shaders.quality() == null) continue;
                    String label = quality ? "Shader quality  " + Shaders.quality()
                            : reload ? "Reload shaders" : "Shaders  " + Shaders.name();
                    if (!find.isEmpty() && !(label + " shaders pack cinema vivid").toLowerCase(Locale.ROOT).contains(find)) continue;
                    e.widget = new GuiButton(quality ? 5 : reload ? 4 : 3, 0, 0, HALF, 20, label);
                    if (quality) e.widget.enabled = Shaders.enabled() != null;
                } else if (p[i] instanceof Feature) {
                    Feature f = e.feature = (Feature) p[i];
                    if (!f.available()) continue;
                    if (!find.isEmpty() && !(name(f) + " " + f.id + " " + f.text + " " + p[1]).toLowerCase(Locale.ROOT).contains(find)) continue;
                } else {
                    GameSettings.Options o = (GameSettings.Options) p[i];
                    if (o == GameSettings.Options.ATTACK_INDICATOR && mc.gameSettings.getKeyBinding(o) == null) continue;
                    String label = mc.gameSettings.getKeyBinding(o);
                    if (!find.isEmpty() && !(label + " " + p[1]).toLowerCase(Locale.ROOT).contains(find)) continue;
                    e.widget = o == GameSettings.Options.FRAMERATE_LIMIT ? new LimitSlider(mc, o.getOrdinal())
                            : o.isFloat() ? new GuiOptionSlider(o.getOrdinal(), 0, 0, o) : new GuiOptionButton(o.getOrdinal(), 0, 0, o, label);
                }
                if (!any) {
                    any = true;
                    h.y = y;
                    entries.add(h);
                    y += 21;
                }
                if (e.feature != null && column == 1) {
                    column = 0;
                    y += ROW;
                }
                e.y = y;
                if (e.feature != null) {
                    y += ROW;
                } else {
                    e.widget.x = left + (column == 0 ? 0 : WIDE - HALF);
                    if (column == 1) y += ROW;
                    column ^= 1;
                }
                entries.add(e);
            }
            if (column == 1) y += ROW;
            if (any) y += 4; else y = before;
        }
        content = y;
        scroll(0);
    }

    private static String name(Feature f) {
        String s = f.id.substring(f.id.indexOf('.') + 1), out = "";
        for (char c : s.toCharArray()) out += Character.isUpperCase(c) ? " " + Character.toLowerCase(c) : "" + c;
        switch (f) {
            case GL: return "Fewer OpenGL calls";
            case BATCH: return "Combined drawing";
            case MODELS: return "Fast models";
            case TERRAIN: return "Shared land buffers";
            case WALK: return "Fast land culling";
            case FACES: return "Skip hidden sides";
            case UPLOADS: return "Upload budget";
            case BUILDERS: return "Background builders";
            case NEARBY: return "Deferred changes nearby";
            case MESHER: return "Fast land building";
            case SORT: return "Fast water sorting";
            case PARTICLES: return "Fast particles";
            case CLOUDS: return "Stored clouds";
            case ANIMATIONS: return "Visible animations only";
            case PACING: return "Frame pacing";
            case ERRORS: return "Fewer driver waits";
            case DIRECT: return "Draw into the window";
            case TEXT: return "Fast text";
            case ENTITY_CULL: return "Skip unseen block entities";
            case GARBAGE: return "Less garbage";
            case SETTINGS: return "Antimatter's settings page";
            default: return Character.toUpperCase(out.charAt(0)) + out.substring(1);
        }
    }

    private void scroll(int by) { scroll = Math.max(0, Math.min(scroll + by, content - (height - TOP - BOTTOM))); }

    // ---- drawing

    @Override public void drawScreen(int mx, int my, float partial) {
        drawDefaultBackground();
        int left = width / 2 - WIDE / 2, right = left + WIDE, end = height - BOTTOM;
        dirt(TOP, end, 32);
        Feature hint = null;
        boolean inside = my >= TOP && my < end;
        for (Entry e : entries) {
            int y = TOP + e.y - scroll;
            if (y > end || y + 22 < TOP) continue;
            if (e.heading != null) {
                drawString(fontRenderer, e.heading, left + 1, y + 6, MINT);
                drawRect(left + 8 + fontRenderer.getStringWidth(e.heading), y + 10, right, y + 11, 0xFF3A4A44);
            } else if (e.widget != null) {
                e.widget.y = y;
                e.widget.drawButton(mc, inside ? mx : -1, inside ? my : -1, partial);
            } else {
                boolean over = inside && mx >= left && mx < right && my >= y && my < y + 20;
                row(left, y, over);
                boolean on = Config.wanted(e.feature);
                String broken = Guard.reason(e.feature), state = on && broken != null ? "Off this session" : on ? "On" : "Off";
                drawString(fontRenderer, name(e.feature), left + 6, y + 6, 0xFFFFFF);
                drawString(fontRenderer, state, right - 7 - fontRenderer.getStringWidth(state), y + 6, on && broken == null ? MINT : 0xA0A0A0);
                if (over) hint = e.feature;
            }
        }
        if (entries.isEmpty()) drawCenteredString(fontRenderer, "Nothing found", width / 2, TOP + 20, 0xA0A0A0);
        dirt(0, TOP, 64);
        dirt(end, height, 64);
        fade(TOP, 4, true);
        fade(end - 4, 4, false);
        int room = end - TOP;
        if (content > room) {
            int size = Math.max(16, room * room / content), at = TOP + (room - size) * scroll / (content - room);
            drawRect(right + 1, TOP, right + 7, end, 0xFF000000);
            drawRect(right + 1, at, right + 7, at + size, 0xFFC0C0C0);
        }
        drawString(fontRenderer, "Video Settings", left + 18, 9, 0xFFFFFF);
        search.drawTextBox();
        if (search.getText().isEmpty() && !search.isFocused()) drawString(fontRenderer, "Search all settings...", left + 117, 9, 0x808080);
        button(right - 17, 4, 17, 18, "x", mx, my);
        for (int i = 0; i < Presets.LABELS.length; i++) {
            int x = left + Presets.left(i), w = Presets.width(i);
            boolean selected = presets.selected() == i;
            boolean over = mx >= x && mx < x + w && my >= 27 && my < 46;
            drawRect(x, 27, x + w, 46, selected ? 0xFF000000 | MINT : 0xFF000000);
            drawRect(x + 1, 28, x + w - 1, 45, selected ? 0xFF214B3C : over ? 0xFF4A4D56 : 0xFF30343C);
            drawCenteredString(fontRenderer, Presets.LABELS[i], x + w / 2, 33, selected ? MINT : 0xFFFFFF);
        }
        for (int i = 0; i < TABS.length; i++) {
            int x = left + i * 104, w = 102;
            boolean here = i == page && search.getText().trim().isEmpty();
            drawRect(x, here ? 52 : 55, x + w, 72, here ? 0xFF33443E : 0xFF252A33);
            drawRect(x, here ? 52 : 55, x + w, here ? 54 : 56, here ? 0xFF000000 | MINT : 0xFF5A6270);
            drawCenteredString(fontRenderer, TABS[i], x + w / 2, 60, here ? MINT : 0xFFFFFF);
        }
        done.drawButton(mc, mx, my, partial);
        small(ANTIMATTER, false);
        if (Shaders.installed()) small(SHADERS, true);
        if (hint != null) {
            List<String> lines = new ArrayList<String>(fontRenderer.listFormattedStringToWidth(hint.text, 200));
            String broken = Guard.reason(hint);
            if (broken != null) lines.addAll(fontRenderer.listFormattedStringToWidth("\u00a7eOff this session: " + broken, 200));
            if (restart) lines.add("\u00a77Changes count from the next start on.");
            drawHoveringText(lines, mx, my);
        }
    }

    private static final String ANTIMATTER = installed("Antimatter", "/antimatter-install.properties"),
            SHADERS = installed("Antimatter Shaders", "/antimatter-addons/antimatter_shaders.properties");

    /** The name and the version that is really installed. */
    private static String installed(String name, String file) {
        Properties p = new Properties();
        try {
            java.io.InputStream in = VideoSettings.class.getResourceAsStream(file);
            if (in == null) return name;
            try { p.load(in); } finally { in.close(); }
        } catch (java.io.IOException unreadable) { return name; }
        return (name + " " + p.getProperty("version", "")).trim();
    }

    /** At the bottom of the screen, left or right, three quarters of the size of other text. */
    private void small(String text, boolean right) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(right ? width - 4 - fontRenderer.getStringWidth(text) * .75F : 4, height - 9, 0);
        GlStateManager.scale(.75F, .75F, 1);
        drawString(fontRenderer, text, 0, 0, 0x808080);
        GlStateManager.popMatrix();
    }

    private void button(int x, int y, int w, int h, String text, int mx, int my) {
        boolean over = mx >= x && mx < x + w && my >= y && my < y + h;
        drawRect(x, y, x + w, y + h, 0xFF000000);
        drawRect(x + 1, y + 1, x + w - 1, y + h - 1, over ? 0xFF505050 : 0xFF2A2A2A);
        drawCenteredString(fontRenderer, text, x + w / 2 + 1, y + 5, over ? 0xFFFFFF : 0xA0A0A0);
    }

    /** A button as wide as the page, put together from the two ends of the game's picture. */
    private void row(int x, int y, boolean over) {
        mc.getTextureManager().bindTexture(BUTTONS);
        GlStateManager.color(1, 1, 1, 1);
        int v = over ? 86 : 66;
        drawTexturedModalRect(x, y, 0, v, 155, 20);
        drawTexturedModalRect(x + 155, y, 200 - 155, v, 155, 20);
    }

    private static final net.minecraft.util.ResourceLocation BUTTONS = new net.minecraft.util.ResourceLocation("textures/gui/widgets.png");

    private void dirt(int y0, int y1, int light) {
        Tessellator t = Tessellator.getInstance();
        BufferBuilder b = t.getBuffer();
        mc.getTextureManager().bindTexture(OPTIONS_BACKGROUND);
        GlStateManager.color(1, 1, 1, 1);
        b.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        b.pos(0, y1, 0).tex(0, y1 / 32F).color(light, light, light, 255).endVertex();
        b.pos(width, y1, 0).tex(width / 32F, y1 / 32F).color(light, light, light, 255).endVertex();
        b.pos(width, y0, 0).tex(width / 32F, y0 / 32F).color(light, light, light, 255).endVertex();
        b.pos(0, y0, 0).tex(0, y0 / 32F).color(light, light, light, 255).endVertex();
        t.draw();
    }

    private void fade(int y, int h, boolean down) { drawGradientRect(0, y, width, y + h, down ? 0xFF000000 : 0, down ? 0 : 0xFF000000); }

    // ---- input

    @Override protected void mouseClicked(int mx, int my, int button) {
        if (button != 0) return;
        int left = width / 2 - WIDE / 2, right = left + WIDE, end = height - BOTTOM;
        search.mouseClicked(mx, my, button);
        if (done.mousePressed(mc, mx, my)) {
            click(done);
            mc.displayGuiScreen(parent);
            return;
        }
        if (my >= 4 && my < 22 && mx >= right - 17 && mx < right) {
            search.setText("");
            fill();
            return;
        }
        for (int i = 0; i < Presets.LABELS.length; i++) {
            int x = left + Presets.left(i);
            if (my < 27 || my >= 46 || mx < x || mx >= x + Presets.width(i)) continue;
            click(done);
            presets.choose(i);
            fill();
            return;
        }
        for (int i = 0; i < TABS.length; i++) if (my >= 52 && my < 72 && mx >= left + i * 104 && mx < left + i * 104 + 102) {
            page = i;
            scroll = 0;
            search.setText("");
            click(done);
            fill();
            return;
        }
        if (my < TOP || my >= end) return;
        if (mx > right && mx < right + 9) {
            bar = true;
            return;
        }
        for (Entry e : entries) {
            int y = TOP + e.y - scroll;
            if (e.feature != null && mx >= left && mx < right && my >= y && my < y + 20) {
                Config.set(e.feature, !Config.wanted(e.feature));
                restart = true;
                click(done);
                return;
            }
            if (e.widget == null || my < y || my >= y + 20) continue;
            e.widget.y = y;
            if (!e.widget.mousePressed(mc, mx, my)) continue;
            click(e.widget);
            if (e.shader != null) {
                if ("Quality".equals(e.shader)) Shaders.nextQuality();
                else Shaders.change("Reload".equals(e.shader));
                fill();
                return;
            }
            if (e.widget instanceof GuiOptionSlider || e.widget instanceof LimitSlider) {
                held = e.widget;
            } else {
                GameSettings.Options o = ((GuiOptionButton) e.widget).getOption();
                int scale = mc.gameSettings.guiScale;
                mc.gameSettings.setOptionValue(o, 1);
                e.widget.displayString = mc.gameSettings.getKeyBinding(o);
                presets.changed();
                if (scale != mc.gameSettings.guiScale) resize();
            }
            return;
        }
    }

    private void click(GuiButton b) { b.playPressSound(mc.getSoundHandler()); }

    private void resize() {
        ScaledResolution r = new ScaledResolution(mc);
        setWorldAndResolution(mc, r.getScaledWidth(), r.getScaledHeight());
    }

    @Override protected void mouseReleased(int mx, int my, int button) {
        bar = false;
        if (held != null) {
            held.mouseReleased(mx, my);
            presets.changed();
        }
        held = null;
    }

    @Override protected void mouseClickMove(int mx, int my, int button, long time) {
        int room = height - TOP - BOTTOM;
        if (bar && content > room) {
            int size = Math.max(16, room * room / content);
            scroll = 0;
            scroll((my - TOP - size / 2) * (content - room) / Math.max(1, room - size));
        }
    }

    @Override public void handleMouseInput() {
        try {
            super.handleMouseInput();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) { // only Forge's version of the class says that it may throw one
            throw new RuntimeException(e);
        }
        int w = Mouse.getEventDWheel();
        if (w != 0) scroll(w > 0 ? -ROW : ROW);
    }

    @Override protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (search.textboxKeyTyped(c, key)) {
            scroll = 0;
            fill();
        }
    }

    @Override public void updateScreen() { search.updateCursorCounter(); }
}
