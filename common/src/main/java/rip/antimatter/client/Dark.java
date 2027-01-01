package rip.antimatter.client;

import rip.antimatter.early.Tint;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import rip.antimatter.core.Config;
import rip.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * All of Minecraft in the dark look: pictures of panels are made anew by {@link Dye} when they are first drawn, from the resource pack in use,
 * and drawn in place of the game's while "In All Menus" is on. Nothing is made and nothing is kept while it is off. Render thread.
 * Pictures of other mods are not touched, and slots, scroll bars and dark words only change where the panel below them did.
 */
public final class Dark {
    private static final ResourceLocation SHEET = ResourceLocation.fromNamespaceAndPath("antimatter", "dark/sprites"), SAME = ResourceLocation.fromNamespaceAndPath("antimatter", "dark/same"),
            PALE = ResourceLocation.fromNamespaceAndPath("antimatter", "dark/pale"); // a light panel in the colours of a resource pack: stays, with dark words on it
    private static final Map<ResourceLocation, ResourceLocation> pictures = new HashMap<>();
    /** 0: as it is, 1: changed, 2: changed on a changed panel, 3: a control, as the screen it is on. */
    private static final Map<TextureAtlasSprite, Integer> sprites = new IdentityHashMap<>();
    private static Sheet sheet;
    private static Screen seen, changed, pale;
    private static boolean light;
    private static boolean ours;
    private static volatile boolean broken;

    /** Lies like the game's own collection of sprites, but only holds the changed ones. */
    private static final class Sheet extends AbstractTexture {
        final int w, h;

        Sheet(int w, int h) {
            this.w = w;
            this.h = h;
            TextureUtil.prepareImage(getId(), w, h);
            setFilter(false, false);
        }

        void put(NativeImage i, int x, int y) {
            bind();
            i.upload(0, x, y, false);
        }

        @Override
        public void load(ResourceManager m) {
        }
    }

    private Dark() {
    }

    public static boolean on() {
        return Config.themeGame && !broken;
    }

    private static void failed(Throwable t) {
        broken = true;
        Log.warn("Menus outside of the settings keep Minecraft's own pictures for this session: " + t);
    }

    /** Resource packs changed. */
    public static void forget() {
        if (pictures.isEmpty() && sprites.isEmpty()) return;
        if (!RenderSystem.isOnRenderThread()) {
            Minecraft.getInstance().execute(Dark::forget);
            return;
        }
        var t = Minecraft.getInstance().getTextureManager();
        for (ResourceLocation r : pictures.values()) if (r != SAME && r != PALE) t.release(r);
        if (sheet != null) t.release(SHEET);
        sheet = null;
        pictures.clear();
        sprites.clear();
        seen = changed = pale = null;
    }

    /** The panel below is dark: the screen is the game's, or it shows one of the changed panels. */
    private static boolean panel() {
        Screen s = Minecraft.getInstance().screen;
        if (s == null) return false;
        if (s != seen) {
            seen = s;
            ours = s.getClass().getName().startsWith("net.minecraft.");
        }
        return pale != s && (ours || changed == s);
    }

    /** The settings pages have a switch of their own. */
    private static boolean control() {
        Screen s = Minecraft.getInstance().screen;
        return s == null || GlowUi.on(s);
    }

    public static ResourceLocation picture(ResourceLocation id) {
        if (!on()) return id;
        ResourceLocation r = pictures.get(id);
        if (r == null) {
            if (!RenderSystem.isOnRenderThread()) return id;
            pictures.put(id, r = make(id));
        }
        if (r == SAME) return id;
        Screen s = Minecraft.getInstance().screen;
        if (r == PALE) {
            pale = s;
            return id;
        }
        changed = s;
        if (pale == s) pale = null;
        return r;
    }

    private static ResourceLocation make(ResourceLocation id) {
        String p = id.getPath();
        if (!id.getNamespace().equals("minecraft") || !p.startsWith("textures/gui/") || !p.endsWith(".png") || !Dye.picture(p.substring(13, p.length() - 4))) return SAME;
        try {
            NativeImage i = dyed(id, p.substring(13, p.length() - 4), 0, 0);
            if (i == null) return light ? PALE : SAME;
            ResourceLocation r = ResourceLocation.fromNamespaceAndPath("antimatter", "dark/" + p);
            Minecraft.getInstance().getTextureManager().register(r, new DynamicTexture(i));
            return r;
        } catch (IOException | RuntimeException e) {
            failed(e);
            return SAME;
        }
    }

    /** The changed picture, or null if it stays. w: what size it has to have, 0: any. */
    private static NativeImage dyed(ResourceLocation id, String name, int w, int h) throws IOException {
        Optional<Resource> file = Minecraft.getInstance().getResourceManager().getResource(id);
        if (file.isEmpty()) return null;
        NativeImage i;
        try (InputStream in = file.get().open()) {
            i = NativeImage.read(in);
        }
        int iw = i.getWidth(), ih = i.getHeight();
        if (w != 0 && (iw != w || ih != h)) { // it moves
            i.close();
            return null;
        }
        int[] px = new int[iw * ih];
        for (int k = 0; k < px.length; k++) px[k] = swap(i.getPixelRGBA(k % iw, k / iw));
        boolean done = Dye.dye(name, px, iw, ih);
        light = Dye.light(px);
        if (!done || light && w == 0) {
            i.close();
            return null;
        }
        for (int k = 0; k < px.length; k++) i.setPixelRGBA(k % iw, k / iw, swap(Tint.light(px[k])));
        return i;
    }

    /** Red and blue change places. */
    private static int swap(int c) {
        return c & 0xFF00FF00 | (c & 255) << 16 | c >> 16 & 255;
    }

    /** Where a sprite of the interface is drawn from. */
    public static ResourceLocation sprite(TextureAtlasSprite s) {
        if (!on()) return s.atlasLocation();
        Integer k = sprites.get(s);
        if (k == null) {
            if (!RenderSystem.isOnRenderThread()) return s.atlasLocation();
            sprites.put(s, k = add(s));
        }
        return k == 1 || k == 2 && panel() || k == 3 && control() ? SHEET : s.atlasLocation();
    }

    private static int add(TextureAtlasSprite s) {
        ResourceLocation id = s.contents().name();
        String name = id.getPath();
        if (!id.getNamespace().equals("minecraft") || !s.atlasLocation().getPath().equals("textures/atlas/gui.png") || !Dye.sprite(name)) return 0;
        int w = s.contents().width(), h = s.contents().height(), all = Math.round(w / (s.getU1() - s.getU0())), high = Math.round(h / (s.getV1() - s.getV0()));
        try (NativeImage i = dyed(id.withPath("textures/gui/sprites/" + name + ".png"), name, w, h)) {
            if (i == null) return 0;
            if (sheet == null) Minecraft.getInstance().getTextureManager().register(SHEET, sheet = new Sheet(all, high));
            sheet.put(i, Math.round(s.getU0() * all), Math.round(s.getV0() * high));
            return name.startsWith("container/") || name.startsWith("recipe_book/") ? 2 : name.startsWith("widget/") ? 3 : 1;
        } catch (IOException | RuntimeException e) {
            failed(e);
            return 0;
        }
    }

    /** Dark words on a panel that is dark now become light. */
    public static int text(int c) {
        if (!Config.themeGame) return c;
        int now;
        switch (c & 0xFFFFFF) {
            case 0x404040 -> now = 0xBEBEBE; // titles
            case 0x685E4A -> now = 0x9C9C9C; // enchantments
            case 0x342F25 -> now = 0x585858; // and those that cannot be had
            default -> {
                return c;
            }
        }
        return !broken && panel() ? c & 0xFF000000 | now : c;
    }

    /** Words of the light messages at the edge of the screen. */
    public static int toast(int c) {
        if (!on()) return c;
        return switch (c) {
            case 0xFF500050 -> 0xFFFFFFFF;
            case 0xFF000000 -> 0xFFB0B0B0;
            default -> c;
        };
    }
}
