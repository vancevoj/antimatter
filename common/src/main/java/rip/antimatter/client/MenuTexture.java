package rip.antimatter.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;

/** One registered GPU image. The texture manager releases its image and view together. */
public final class MenuTexture extends AbstractTexture {
    public MenuTexture(GpuTexture image, GpuTextureView view, GpuSampler filter) {
        texture = image;
        textureView = view;
        sampler = filter;
    }

    public static MenuTexture upload(Identifier name, NativeImage source) {
        var device = RenderSystem.getDevice();
        var image = device.createTexture(name::toString, 5, GpuFormat.RGBA8_UNORM, source.getWidth(), source.getHeight(), 1, 1);
        try {
            device.createCommandEncoder().writeToTexture(image, source);
            return new MenuTexture(image, device.createTextureView(image), RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
        } catch (RuntimeException failure) {
            image.close();
            throw failure;
        }
    }
}
