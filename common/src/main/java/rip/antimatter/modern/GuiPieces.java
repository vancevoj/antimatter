package rip.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import rip.antimatter.client.Dark;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.gui.GuiMetadataSection;
import net.minecraft.client.resources.metadata.gui.GuiSpriteScaling;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

import java.util.Locale;
import java.util.Objects;

/**
 * Pictures and rectangles of the interface ({@code gui.spriteBatch}). Hearts, food, armour, slots and backgrounds stand
 * where they stood in the frame before. The game looks each one up again and makes five objects for it; here the
 * finished piece is found by what it is made of and used again. Render thread.
 */
public final class GuiPieces {
    private static final int SIZE = 2048;

    private static final class Piece {
        Object what;
        RenderPipeline pipeline;
        int x, y, w, h, color, color2;
        final Matrix3x2f pose = new Matrix3x2f();
        ScreenRectangle scissor;
        GuiElementRenderState state;
    }

    private static final Piece[] PIECES = new Piece[SIZE];
    private static final Object RECTANGLE = new Object();
    private static TextureSetup setup;
    private static long used, made;

    private GuiPieces() {
    }

    /** An atlas is made anew. */
    public static void forget() {
        if (!RenderSystem.isOnRenderThread()) {
            Minecraft.getInstance().execute(GuiPieces::forget);
            return;
        }
        java.util.Arrays.fill(PIECES, null);
        setup = null;
    }

    private static Piece at(Object what, RenderPipeline pipeline, int x, int y, int w, int h, int color, int color2) {
        int k = System.identityHashCode(what) * 31 + x;
        k = k * 31 + y;
        k = k * 31 + w;
        k = k * 31 + h;
        k = k * 31 + color;
        k *= 0x9E3779B9;
        int i = k >>> 21;
        Piece p = PIECES[i];
        return p != null ? p : (PIECES[i] = new Piece());
    }

    private static boolean is(Piece p, Object what, RenderPipeline pipeline, int x, int y, int w, int h, int color, int color2, Matrix3x2fc pose, ScreenRectangle scissor) {
        return p.state != null && p.what == what && p.x == x && p.y == y && p.w == w && p.h == h && p.color == color && p.color2 == color2 && p.pipeline == pipeline && p.pose.equals(pose) && Objects.equals(p.scissor, scissor);
    }

    private static GuiElementRenderState put(Piece p, Object what, RenderPipeline pipeline, int x, int y, int w, int h, int color, int color2, Matrix3x2fc pose, ScreenRectangle scissor, GuiElementRenderState state) {
        p.what = what;
        p.pipeline = pipeline;
        p.x = x;
        p.y = y;
        p.w = w;
        p.h = h;
        p.color = color;
        p.color2 = color2;
        p.pose.set(pose);
        p.scissor = scissor;
        p.state = state;
        made++;
        return state;
    }

    /** {@code blitSprite} of a picture that is only stretched; null: the game does it. */
    public static GuiElementRenderState sprite(TextureAtlas atlas, RenderPipeline pipeline, Identifier location, int x, int y, int w, int h, int color, Matrix3x2fc pose, ScreenRectangle scissor) {
        if (w == 0 || h == 0 || !Dark.keeps(location)) return null;
        Piece p = at(location, pipeline, x, y, w, h, color, 0);
        if (is(p, location, pipeline, x, y, w, h, color, 0, pose, scissor)) {
            used++;
            return p.state;
        }
        TextureAtlasSprite s = atlas.getSprite(location);
        if (!(s.contents().getAdditionalMetadata(GuiMetadataSection.TYPE).orElse(GuiMetadataSection.DEFAULT).scaling() instanceof GuiSpriteScaling.Stretch)) return null;
        var texture = Minecraft.getInstance().getTextureManager().getTexture(Dark.sprite(s));
        return put(p, location, pipeline, x, y, w, h, color, 0, pose, scissor, new BlitRenderState(pipeline, setup(texture.getTextureView(), texture.getSampler()), new Matrix3x2f(pose), x, y, x + w, y + h, s.getU0(), s.getU1(), s.getV0(), s.getV1(), color, scissor));
    }

    /** {@code innerFill} without a texture. */
    public static GuiElementRenderState rectangle(RenderPipeline pipeline, int x0, int y0, int x1, int y1, int color, int color2, Matrix3x2fc pose, ScreenRectangle scissor) {
        Piece p = at(RECTANGLE, pipeline, x0, y0, x1, y1, color, color2);
        if (is(p, RECTANGLE, pipeline, x0, y0, x1, y1, color, color2, pose, scissor)) {
            used++;
            return p.state;
        }
        return put(p, RECTANGLE, pipeline, x0, y0, x1, y1, color, color2, pose, scissor, new ColoredRectangleRenderState(pipeline, TextureSetup.noTexture(), new Matrix3x2f(pose), x0, y0, x1, y1, color, color2, scissor));
    }

    private static TextureSetup setup(GpuTextureView view, GpuSampler sampler) {
        TextureSetup s = setup;
        return s != null && s.texure0() == view && s.sampler0() == sampler ? s : (setup = TextureSetup.singleTexture(view, sampler));
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Interface pieces: %s, %d used again, %d made", Feature.HUD_BATCH.on() ? "kept" : "off", used, made);
    }
}
