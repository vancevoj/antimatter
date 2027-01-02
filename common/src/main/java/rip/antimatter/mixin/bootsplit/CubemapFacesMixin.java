package rip.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import rip.antimatter.boot.Faces;
import net.minecraft.client.renderer.texture.CubeMapTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;

import java.io.IOException;

/** The six pictures behind the title are read side by side (see {@link Faces}). */
@Mixin(CubeMapTexture.class)
abstract class CubemapFacesMixin {
    @WrapMethod(method = "loadContents(Lnet/minecraft/server/packs/resources/ResourceManager;)Lnet/minecraft/client/renderer/texture/TextureContents;")
    private TextureContents antimatter$faces(ResourceManager manager, Operation<TextureContents> own) throws IOException {
        TextureContents c = Faces.read(manager, ((CubeMapTexture) (Object) this).resourceId());
        return c != null ? c : own.call(manager);
    }
}
