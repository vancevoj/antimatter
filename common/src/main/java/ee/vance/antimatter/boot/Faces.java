package ee.vance.antimatter.boot;

import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.CubemapTextureProvider;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** The six pictures of a surrounding (3.4 MB of PNG behind the title), each unpacked and turned on a core of its own. */
public final class Faces {
    private Faces() {
    }

    /** Null: something is unusual, the game's own code says what. */
    public static TextureContents read(ResourceManager manager, Identifier id) {
        if (!Feature.BOOT_SPLIT.on()) return null;
        String[] names = CubemapTextureProvider.SUFFIXES;
        List<CompletableFuture<NativeImage>> parts = new ArrayList<>();
        for (String n : names) {
            parts.add(CompletableFuture.supplyAsync(() -> {
                try (TextureContents c = TextureContents.load(manager, id.withSuffix(n))) {
                    int w = c.image().getWidth(), h = c.image().getHeight();
                    NativeImage turned = new NativeImage(w, h, false);
                    c.image().copyRect(turned, 0, 0, 0, 0, w, h, false, true);
                    return turned;
                } catch (Exception e) {
                    return null;
                }
            }, Util.backgroundExecutor()));
        }
        List<NativeImage> faces = new ArrayList<>();
        try {
            for (CompletableFuture<NativeImage> p : parts) faces.add(p.join());
            NativeImage a = faces.getFirst();
            for (NativeImage f : faces) if (f == null || f.getWidth() != a.getWidth() || f.getHeight() != a.getHeight() || f.format() != NativeImage.Format.RGBA) return null;
            int w = a.getWidth(), h = a.getHeight();
            NativeImage all = new NativeImage(w, h * names.length, false);
            long size = 4L * w * h;
            for (int i = 0; i < names.length; i++) org.lwjgl.system.MemoryUtil.memCopy(faces.get(i).getPointer(), all.getPointer() + i * size, size);
            return new TextureContents(all, new TextureMetadataSection(true, false, MipmapStrategy.MEAN, 0.0F));
        } catch (CompletionException e) {
            return null;
        } finally {
            for (NativeImage f : faces) if (f != null) f.close();
        }
    }
}
