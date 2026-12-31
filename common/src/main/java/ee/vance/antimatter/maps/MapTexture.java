package ee.vance.antimatter.maps;

import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.DynamicTexture;

/**
 * A map's own texture (vanilla's {@code map/<id>}), given GL storage and pixels only when something still uses it.
 * With the map atlas on, map pixels go to the atlas layer; this texture's storage is not allocated at creation and its
 * pixels are not uploaded on change. Both happen the moment anyone asks for its GL id (vanilla's draw path when the
 * atlas is off or failed, or a mod that binds {@code map/<id>} itself), so whoever samples it sees vanilla's texture.
 */
public final class MapTexture extends DynamicTexture {
    private boolean unprepared;
    private boolean stale;

    private MapTexture(int width, int height, boolean calloc) {
        super(width, height, calloc);
    }

    public static MapTexture create(int width, int height, boolean calloc) {
        return new MapTexture(width, height, calloc);
    }

    /** Called from DynamicTexture's constructor instead of allocating storage. */
    public void deferPrepare() {
        this.unprepared = true;
    }

    public void markStale() {
        this.stale = true;
    }

    @Override
    public int getId() {
        int id = super.getId();
        if ((this.unprepared || this.stale) && RenderSystem.isOnRenderThread() && this.getPixels() != null) {
            if (this.unprepared) {
                this.unprepared = false;
                TextureUtil.prepareImage(id, this.getPixels().getWidth(), this.getPixels().getHeight());
                MapAtlas.lateTextures++;
            }
            if (this.stale) {
                this.stale = false;
                MapAtlas.lateUploads++;
                this.upload(); // binds, which asks getId again with both flags already cleared
            }
        }
        return id;
    }
}
