package rip.antimatter.land;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

/** Read the player's stitched sprites on the draw thread, never on a terrain worker. */
final class LandAtlas {
    private static final String[] NAMES = {
            "tallgrass", "fern", "flower_rose", "flower_blue_orchid", "flower_allium", "flower_houstonia",
            "flower_tulip_red", "flower_tulip_orange", "flower_tulip_white", "flower_tulip_pink",
            "flower_oxeye_daisy", "flower_dandelion",
            "double_plant_sunflower_bottom", "double_plant_sunflower_top",
            "double_plant_syringa_bottom", "double_plant_syringa_top",
            "double_plant_grass_bottom", "double_plant_grass_top",
            "double_plant_fern_bottom", "double_plant_fern_top",
            "double_plant_rose_bottom", "double_plant_rose_top",
            "double_plant_paeonia_bottom", "double_plant_paeonia_top"
    };
    private static final String PREFIX = "minecraft:blocks/";
    private final FloatBuffer coords = BufferUtils.createFloatBuffer(4 * NAMES.length);
    private TextureAtlasSprite first;
    private int atlas, active, old;
    private boolean bound, changed;

    void bind(Minecraft mc, int program) {
        int slot = glGetUniformLocation(program, "am_plant[0]");
        if (slot < 0) return;
        TextureMap map = mc.getTextureMapBlocks();
        TextureAtlasSprite grass = map.getAtlasSprite(PREFIX + "tallgrass");
        int texture = map.getGlTextureId();
        if (grass == null || texture <= 0) return;
        if (first != grass || atlas != texture || coords.get(0) != grass.getMinU() || coords.get(1) != grass.getMinV()) {
            coords.clear();
            for (String name : NAMES) {
                TextureAtlasSprite sprite = map.getAtlasSprite(PREFIX + name);
                if (sprite == null) sprite = grass;
                coords.put(sprite.getMinU()).put(sprite.getMinV()).put(sprite.getMaxU()).put(sprite.getMaxV());
            }
            coords.flip();
            first = grass;
            atlas = texture;
        }
        glUniform4(slot, coords);
        use(texture);
    }

    /** Preserve Minecraft's animated surface pattern until individual blocks are subpixel. */
    void bindLake(Minecraft mc, int program) {
        // A direct shader needs the mean alone to recover the water's biome tint.
        int color = glGetUniformLocation(program, "stillMean");
        if (color < 0) return;
        int mean = LandWorld.still;
        glUniform4f(color,
                (mean >> 16 & 255) / 255f, (mean >> 8 & 255) / 255f, (mean & 255) / 255f, (mean >>> 24) / 255f);
        int tile = glGetUniformLocation(program, "stillTile");
        if (tile < 0) return;
        TextureMap map = mc.getTextureMapBlocks();
        TextureAtlasSprite sprite = map.getAtlasSprite(PREFIX + "water_still");
        int texture = map.getGlTextureId();
        if (sprite == null || texture <= 0) {
            glUniform4f(tile, 0, 0, 0, 0);
            return;
        }
        glUniform4f(tile, sprite.getMinU(), sprite.getMinV(), sprite.getMaxU(), sprite.getMaxV());
        use(texture);
    }

    /** The picture of all blocks, until {@link #release}. */
    void blocks(Minecraft mc) {
        use(mc.getTextureMapBlocks().getGlTextureId());
    }

    private void use(int texture) {
        active = glGetInteger(GL_ACTIVE_TEXTURE);
        if (active != GL_TEXTURE0) glActiveTexture(GL_TEXTURE0);
        old = glGetInteger(GL_TEXTURE_BINDING_2D);
        bound = true;
        changed = old != texture;
        if (changed) glBindTexture(GL_TEXTURE_2D, texture);
    }

    void release() {
        if (!bound) return;
        if (changed) glBindTexture(GL_TEXTURE_2D, old);
        if (active != GL_TEXTURE0) glActiveTexture(active);
        bound = false;
    }
}
