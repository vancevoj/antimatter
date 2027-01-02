package rip.antimatter.early;

import java.util.*;
import java.nio.file.*;
import java.io.IOException;
import rip.antimatter.core.Feature;

/** Read pack layout data only. Never execute scripts or follow links during startup. */
final class FancyTitle {
    static final String A_NONE = "", A_SINGLEPLAYER = "singleplayer", A_MULTIPLAYER = "multiplayer", A_OPTIONS = "options",
            A_LANGUAGE = "language", A_QUIT = "quit", A_REALMS = "realms", A_MODS = "mods", A_ACCESSIBILITY = "accessibility",
            A_CREDITS = "credits", A_JOIN_LAST = "join_last_world", A_OPEN = "open:", A_LINK = "link:", A_OTHER = "other:";

    private static final String[] IDS = {"mc_titlescreen_singleplayer_button","mc_titlescreen_multiplayer_button",
        "mc_titlescreen_realms_button","mc_titlescreen_options_button","mc_titlescreen_quit_button",
        "mc_titlescreen_language_button","titlescreen_mods_button","mc_titlescreen_accessibility_button"};
    private static final String[] ACTION = {A_SINGLEPLAYER,A_MULTIPLAYER,A_REALMS,A_OPTIONS,A_QUIT,A_LANGUAGE,A_MODS,A_ACCESSIBILITY};
    final List<FancyLayout> layouts;
    final List<Item> entries = new ArrayList<>();
    final Map<String, Item> byName = new HashMap<>();
    FancyLayout.Block background;
    boolean logo = true, version = true, supported = true;
    int width, height;

    static FancyTitle load() {
        if (!Feature.BOOT_INSTANT_FANCY.on() || !Instant.forge()) return null;
        Path dir = Instant.gameDir().resolve("config/fancymenu");
        List<FancyLayout> layouts = FancyLayout.forScreen(dir, "title_screen",
                "net.minecraft.client.gui.GuiMainMenu", "net.minecraft.client.gui.screens.TitleScreen");
        if (layouts.isEmpty()) return null;
        try (DirectoryStream<Path> mods = Files.newDirectoryStream(Instant.gameDir().resolve("mods"))) {
            for (Path mod : mods) {
                String name = mod.getFileName().toString().toLowerCase(Locale.ROOT);
                if (name.startsWith("fancymenu") && name.endsWith(".jar")) return new FancyTitle(layouts);
            }
        } catch (IOException | RuntimeException ignored) {}
        return null;
    }

    private FancyTitle(List<FancyLayout> all) {
        layouts = all;
        for (int i=0; i<7; i++) add(new Item(IDS[i], i, null));
        for (FancyLayout l : all) for (FancyLayout.Block b : l.blocks) {
            String id = b.get("instance_identifier", "");
            if (b.type.equals("menu_background") && b.b("show_background", false)) background = b;
            if (id.equals("forge_titlescreen_mods_button")) id = IDS[6];
            if (b.type.equals("vanilla_button")) {
                if (id.equals("minecraft_logo_widget")) logo = !b.b("is_hidden", false);
                else if (id.equals("minecraft_branding_widget")) version = !b.b("is_hidden", false);
                else if (byName.containsKey(id)) byName.get(id).b = b;
                else if (IDS[7].equals(id)) add(new Item(id, 7, b));
                else if (!b.b("is_hidden",false)) supported = false;
            } else if (b.type.equals("element") && !b.b("is_hidden", false)) {
                String type = b.get("element_type", "");
                int button = "custom_button".equals(type) ? Arrays.asList(ACTION).indexOf(actionOf(b)) : -1;
                if (button < 0 && !type.equals("text") && !type.equals("text_v2") && !type.equals("image")) supported = false;
                add(new Item(id,button,b));
            }
        }
        Instant.log("Custom title: " + layouts.size() + " layouts, " + entries.size() + " items, supported=" + supported);
    }

    void add(Item item) {
        entries.add(item);
        if (!item.id.isEmpty()) byName.put(item.id,item);
    }

    int scale(int w, int h, int vanilla) {
        return Math.max(1, Math.min(16, (int)Math.round(layoutScale(layouts, vanilla, w, h))));
    }

    void place(int gw, int gh) {
        if (gw == width && gh == height) return;
        width=gw; height=gh;
        for (Item item:entries) item.placed=false;
        for (Item item:entries) item.place();
    }

    int hit(int x,int y) {
        for (int i=entries.size()-1;i>=0;i--) {
            Item e=entries.get(i);
            if (e.key>=0 && e.visible() && x>=e.x && y>=e.y && x<e.x+e.w && y<e.y+e.h) return e.key;
        }
        return -1;
    }

    boolean background(NavGui g) {
        if (background==null) return false;
        if (background.get("background_type","").contains("color")) {
            g.fill(0,0,width,height,color(background.get("color"),0xff000000));
            return true;
        }
        return image(g,background.get("image_path",background.get("source")),0,0,width,height);
    }

    static boolean image(NavGui g, String src, int x,int y,int w,int h) {
        if (src==null || src.isEmpty()) return false;
        if (!g.hasTexture(src)) {
            VanillaTitle.Img img=null;
            try {
                if (src.startsWith("[source:local]")) {
                    Path base=Instant.gameDir().toRealPath();
                    Path file=base.resolve(src.substring(14).replaceFirst("^/+","")).toRealPath();
                    if (file.startsWith(base) && Files.size(file)<33554432 && file.toString().toLowerCase(Locale.ROOT).matches(".*[.](png|jpe?g)"))
                        img=VanillaTitle.decodeImage(Files.readAllBytes(file));
                } else if (src.startsWith("[source:location]")) {
                    String key=src.substring(17).replaceFirst("^minecraft:","");
                    if (key.startsWith("textures/") && !key.contains("..")) img=g.vt.image(key);
                }
            } catch(IOException | RuntimeException ignored) {}
            g.putTexture(src,img);
        }
        if (g.texture(src)==null) return false;
        g.blit(src,x,y,x+w,y+h,0,0,1,1,-1);
        return true;
    }

    final class Item {
        final String id;
        final int key;
        FancyLayout.Block b;
        boolean placed;
        int x,y,w,h;

        Item(String id,int k,FancyLayout.Block block) {this.id=id;key=k;b=block;}
        boolean visible() {return b==null || !b.b("is_hidden",false) &&
                FancyLayout.requirementsEmpty(b,"element_loading_requirement_container_identifier");}

        void place() {
            if(placed) return;
            placed=true;
            w=key<0?0:Instant.width(key);
            h=20;
            x=Instant.left(key,width); y=Instant.top(key,height);
            if (b==null || "vanilla".equals(b.get("anchor_point"))) return;
            String a=b.get("anchor_point","top-left");
            int[] anchor=anchorPoint(a,width,height);
            Item parent=byName.get(b.get("anchor_point_element",""));
            if ("element".equals(a) && parent!=null) {
                parent.place(); anchor[0]=parent.x; anchor[1]=parent.y;
            }
            x=b.i("advanced_posx",anchor[0]+b.i("x",0));
            y=b.i("advanced_posy",anchor[1]+b.i("y",0));
            w=b.i("advanced_width",b.i("width",w)); h=b.i("advanced_height",b.i("height",h));
            if(b.b("stretch_x",false)) {x=0; w=width;}
            if(b.b("stretch_y",false)) {y=0; h=height;}
            if(b.b("stay_on_screen",false)) {
                x=Math.max(2,Math.min(x,width-2-w)); y=Math.max(2,Math.min(y,height-2-h));
            }
        }

        void draw(NavGui g, String[] labels, int over, int queued) {
            if (!visible()) return;
            if (key<0) {
                if ("image".equals(b.get("element_type"))) image(g,b.get("source"),x,y,w,h);
                else g.text(markdownPlain(b.get("source",b.get("text",""))),x,y,color(b.get("color"),-1),b.b("shadow",true));
                return;
            }
            boolean hot=key==over;
            String label=key==7?"Accessibility":key==2?"Realms":g.vt.tr(labels[key]);
            if (b!=null) label=plain(b.get("label",label));
            boolean custom=b!=null && image(g,b.get(hot?"backgroundhovered":"backgroundnormal",b.get("backgroundnormal")),x,y,w,h);
            if (key==5 && !custom) g.blitTex("textures/gui/widgets.png",x,y,0,hot?126:106,20,20,256,256,-1);
            else if (!custom && (b==null || !b.b("transparent_background",false)))
                g.sprite(hot?"widget/button_highlighted":"widget/button",x,y,w,h);
            int ink=hot?0xffffffa0:-1;
            if (b!=null) ink=color(b.get(hot?"label_hover_color":"label_base_color"),ink);
            if (!label.isEmpty()) g.centered(label,x+w/2,y+(h-8)/2,ink);
            if (key==queued) Nav.queuedMarker(g,x,y,w,h);
        }
    }

    static int[] anchorPoint(String anchor, int gw, int gh) {
        switch (anchor) {
            case "top-centered": return new int[]{gw / 2, 0};
            case "top-right": return new int[]{gw, 0};
            case "mid-left": return new int[]{0, gh / 2};
            case "mid-centered": return new int[]{gw / 2, gh / 2};
            case "mid-right": return new int[]{gw, gh / 2};
            case "bottom-left": return new int[]{0, gh};
            case "bottom-centered": return new int[]{gw / 2, gh};
            case "bottom-right": return new int[]{gw, gh};
            default: return new int[]{0, 0};
        }
    }

    /**
     * The GUI scale the layout forces: {@code setscale} as given, {@code autoscale} scales it by how much smaller the
     * window is than the size the layout was made at (the tighter of width and height) [est: one pack measured, where
     * both give the same number].
     */
    static double layoutScale(List<FancyLayout> ls, double vanillaScale, int fbW, int fbH) {
        double set = 0;
        int bw = 0, bh = 0;
        for (FancyLayout l : ls) {
            for (FancyLayout.Block b : l.all("customization")) {
                String a = b.get("action", "");
                if (a.equals("setscale")) {
                    set = b.d("scale", 0);
                } else if (a.equals("autoscale")) {
                    bw = b.i("basewidth", 0);
                    bh = b.i("baseheight", 0);
                }
            }
        }
        double s = set > 0 ? set : vanillaScale;
        if (bw > 0 && bh > 0) {
            s = s * Math.min((double) fbW / bw, (double) fbH / bh);
        }
        return s > 0 ? s : vanillaScale;
    }

    static String actionOf(FancyLayout.Block b) {
        String block = b.get("button_element_executable_block_identifier");
        if (block == null) {
            return null;
        }
        String list = b.get("[executable_block:" + block + "][type:generic]");
        if (list == null) {
            return null;
        }
        int at = list.indexOf("[executables:");
        if (at < 0) {
            return null;
        }
        String ids = list.substring(at + "[executables:".length(), list.indexOf(']', at));
        for (String id : ids.split(";")) {
            if (id.trim().isEmpty()) {
                continue;
            }
            String prefix = "[executable_action_instance:" + id.trim() + "][action_type:";
            for (Map.Entry<String, String> en : b.p.entrySet()) {
                if (en.getKey().startsWith(prefix)) {
                    String type = en.getKey().substring(prefix.length(), en.getKey().length() - 1);
                    return mapAction(type, en.getValue());
                }
            }
        }
        return null;
    }

    static String mapAction(String type, String value) {
        String val = value == null ? "" : value.trim();
        switch (type) {
            case "opengui": {
                String lc = val.toLowerCase(Locale.ROOT);
                if (lc.equals("select_world_screen") || lc.endsWith(".selectworldscreen")) {
                    return A_SINGLEPLAYER;
                }
                if (lc.equals("join_multiplayer_screen") || lc.endsWith(".joinmultiplayerscreen")) {
                    return A_MULTIPLAYER;
                }
                if (lc.equals("options_screen") || lc.endsWith(".optionsscreen")) {
                    return A_OPTIONS;
                }
                if (lc.equals("language_select_screen") || lc.endsWith(".languageselectscreen")) {
                    return A_LANGUAGE;
                }
                if (lc.equals("accessibility_options_screen") || lc.endsWith(".accessibilityoptionsscreen")) {
                    return A_ACCESSIBILITY;
                }
                if (lc.endsWith(".modlistscreen")) {
                    return A_MODS;
                }
                return A_OPEN + val;
            }
            case "join_last_world": {
                return A_JOIN_LAST;
            }
            case "openlink": {
                return A_LINK + val;
            }
            case "quitgame": {
                return A_QUIT;
            }
            default: {
                return A_OTHER + type;
            }
        }
    }

    static String plain(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§' && i + 1 < s.length()) {
                i++;
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }

    /** Markdown marks FancyMenu's text element reads, removed (bold, italics, headings, code). */
    static String markdownPlain(String s) {
        String t = plain(s);
        t = t.replaceFirst("^#{1,3}\\s+", "");
        return t.replace("**", "").replace("__", "").replace("`", "");
    }

    /** FancyMenu colours: #RRGGBB or #RRGGBBAA. Returns ARGB. */
    static int color(String hex, int def) {
        if (hex == null) {
            return def;
        }
        String h = hex.trim().replace("#", "");
        try {
            if (h.length() == 6) {
                return 0xFF000000 | Integer.parseInt(h, 16);
            }
            if (h.length() == 8) {
                long v = Long.parseLong(h, 16);
                int rgb = (int) (v >>> 8) & 0xFFFFFF;
                int a = (int) (v & 0xFF);
                return (a << 24) | rgb;
            }
        } catch (NumberFormatException ignored) {
            // default
        }
        return def;
    }

}
