package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.Faces;
import net.minecraft.client.renderer.texture.CubemapTextureProvider;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;

import java.io.IOException;

/** The six pictures behind the title are read side by side (see {@link Faces}). */
@Mixin(CubemapTextureProvider.class)
abstract class CubemapFacesMixin {
    @WrapMethod(method = "prepareState(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/TextureContents;")
    private TextureContents antimatter$faces(ResourceManager manager, Identifier id, Operation<TextureContents> own) throws IOException {
        TextureContents c = Faces.read(manager, id);
        return c != null ? c : own.call(manager, id);
    }
}
