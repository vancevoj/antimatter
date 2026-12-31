package ee.vance.antimatter.modern;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * Maps in shared pages ({@code render.mapAtlas}). The game gives every map a texture, a material and a draw of its own.
 * Here a map is a cell of a page of up to 225, so a wall of maps is one draw per page, and its frames can be read by
 * the crowd because their picture is in place before. A cell has one more row and column of pixels on each side, taken
 * from the other end of the map: what the game's repeating texture gives at the rim. A cell is written again only when
 * the server sends new colours, as in the game. Drawn with the game's own text material and nearest sampling.
 */
public final class MapPages {
    private static final int MAP = 128, CELL = MAP + 2;
    private static final Int2ObjectOpenHashMap<Cell> CELLS = new Int2ObjectOpenHashMap<>();
    private static final List<Page> PAGES = new ArrayList<>();
    /** Materials whose quads any core may write: they are not sorted, and only their order within one frame counts. */
    private static volatile RenderType[] free = {};
    private static int[] colours;
    private static boolean checked;
    private static long uploads, read;

    private MapPages() {
    }

    static final class Page {
        final int side;
        final GpuTexture texture;
        final TextureResources resources;
        final Identifier location;
        int used;
        boolean open = true;

        Page(int side) {
            this.side = side;
            GpuDevice d = RenderSystem.getDevice();
            int n = side * CELL, k = PAGES.size(); // the same names again in the next world
            texture = d.createTexture(() -> "Antimatter maps " + k, 7, GpuFormat.RGBA8_UNORM, n, n, 1, 1);
            resources = new TextureResources(texture, d.createTextureView(texture), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            location = Identifier.fromNamespaceAndPath("antimatter", "maps/" + k);
            Minecraft.getInstance().getTextureManager().registerProvider(location, new ExternalTextureProvider(resources));
        }
    }

    public static final class Cell {
        final Page page;
        final int x, y;
        MapItemSavedData data;
        /** The colours that lie in the page. */
        byte[] shown = {};
        boolean stale = true;

        Cell(Page page) {
            this.page = page;
            x = page.used % page.side * CELL;
            y = page.used / page.side * CELL;
            page.used++;
        }

        public Identifier location() {
            return page.location;
        }

        /** The map's own quad, on its place in the page. */
        public SubmitNodeCollector.CustomGeometryRenderer quad(int light) {
            float n = page.side * CELL, u0 = (x + 1) / n, v0 = (y + 1) / n, u1 = (x + 1 + MAP) / n, v1 = (y + 1 + MAP) / n;
            return (PoseStack.Pose pose, VertexConsumer to) -> {
                to.addVertex(pose, 0.0F, 128.0F, -0.01F).setColor(-1).setUv(u0, v1).setLight(light);
                to.addVertex(pose, 128.0F, 128.0F, -0.01F).setColor(-1).setUv(u1, v1).setLight(light);
                to.addVertex(pose, 128.0F, 0.0F, -0.01F).setColor(-1).setUv(u1, v0).setLight(light);
                to.addVertex(pose, 0.0F, 0.0F, -0.01F).setColor(-1).setUv(u0, v0).setLight(light);
            };
        }
    }

    static boolean free(RenderType type) {
        for (RenderType t : free) if (t == type) return true;
        return false;
    }

    /**
     * Before another core reads this frame: its map (if it holds one) is in its cell. False: the game thread has to
     * read the frame. A map with new colours that nobody sees right now waits.
     */
    static boolean ready(ItemFrame e, BooleanSupplier visible) {
        MapId id = e.getItem().get(DataComponents.MAP_ID);
        if (id == null) return true;
        MapItemSavedData data = e.level().getMapData(id);
        if (data == null) return true;
        Cell c = data.antimatter$cell;
        if (c != null && c.page.open && c.data == data && !c.stale) return Feature.MAP_ATLAS.on();
        return Feature.MAP_ATLAS.on() && visible.getAsBoolean() && cell(id, data) != null;
    }

    /** The cell of a map, up to date; null: the game's own texture has to do. Another core only finds what {@link #ready} put there. */
    public static Cell cell(MapId id, MapItemSavedData data) {
        Cell c = data.antimatter$cell;
        if (c != null && c.page.open && c.data == data && !c.stale) return Feature.MAP_ATLAS.on() ? c : null;
        if (!Feature.MAP_ATLAS.on() || !RenderSystem.isOnRenderThread()) return null;
        try {
            c = CELLS.get(id.id());
            if (c == null) CELLS.put(id.id(), c = new Cell(page()));
            c.data = data;
            data.antimatter$cell = c;
            write(c);
            return c;
        } catch (Throwable t) {
            Guard.fail(Feature.MAP_ATLAS, t);
            return null;
        }
    }

    private static Page page() {
        if (!PAGES.isEmpty()) {
            Page p = PAGES.getLast();
            if (p.used < p.side * p.side) return p;
        }
        Page p = new Page(PAGES.isEmpty() ? 4 : PAGES.size() == 1 ? 8 : 15);
        PAGES.add(p);
        RenderType[] f = new RenderType[PAGES.size() + 1];
        f[0] = RenderTypes.text(Sheets.MAP_DECORATIONS_SHEET);
        for (int i = 0; i < PAGES.size(); i++) f[i + 1] = RenderTypes.text(PAGES.get(i).location);
        free = f;
        return p;
    }

    private static void write(Cell c) {
        if (colours == null) {
            int[] t = new int[256];
            for (int i = 0; i < 256; i++) t[i] = ARGB.toABGR(MapColor.getColorFromPackedId(i));
            colours = t;
        }
        byte[] from = c.data.colors;
        try (NativeImage image = new NativeImage(CELL, CELL, false)) {
            long p = MemoryUtil.memAddress(image.getPixelBytes());
            for (int y = 0; y < CELL; y++) {
                int row = (y + MAP - 1 & MAP - 1) * MAP;
                for (int x = 0; x < CELL; x++, p += 4) MemoryUtil.memPutInt(p, colours[from[row + (x + MAP - 1 & MAP - 1)] & 255]);
            }
            image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), c.page.texture, 0, 0, c.x, c.y);
        }
        c.shown = from.clone();
        c.stale = false;
        uploads++;
        if (!checked) {
            checked = true;
            check(c);
        }
    }

    /** Once: the first map is read back from the graphics card and held against the game's colours. */
    private static void check(Cell c) {
        byte[] from = c.data.colors.clone();
        GpuDevice d = RenderSystem.getDevice();
        GpuBuffer b = d.createBuffer(() -> "Antimatter map check", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, (long) MAP * MAP * 4);
        d.createCommandEncoder().copyTextureToBuffer(c.page.texture, b, 0L, 0, c.x + 1, c.y + 1, MAP, MAP);
        RenderSystem.queueFencedTask(() -> {
            try (var view = b.map(true, false)) {
                ByteBuffer data = view.data();
                long p = MemoryUtil.memAddress(data);
                for (int i = 0; i < MAP * MAP; i++) {
                    if (MemoryUtil.memGetInt(p + i * 4L) != ARGB.toABGR(MapColor.getColorFromPackedId(from[i]))) {
                        Guard.disable(Feature.MAP_ATLAS, "a map came out different on the graphics card");
                        break;
                    }
                    read++;
                }
            } catch (Throwable t) {
                Guard.fail(Feature.MAP_ATLAS, t);
            }
            b.close();
        });
    }

    /** The server sent something about a map: often only where its marks are now. */
    public static void changed(MapId id, MapItemSavedData data) {
        Cell c = CELLS.get(id.id());
        if (c != null && !Arrays.equals(c.shown, data.colors)) c.stale = true;
    }

    /** Another world. */
    public static void clear() {
        for (Page p : PAGES) {
            p.open = false;
            Minecraft.getInstance().getTextureManager().release(p.location);
            p.resources.close();
        }
        PAGES.clear();
        CELLS.clear();
        free = new RenderType[0];
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Maps: %s, %d maps on %d pages, %d times written, %d pixels read back and equal", Feature.MAP_ATLAS.on() ? "in shared pages" : "a texture each", CELLS.size(), PAGES.size(), uploads, read);
    }
}
