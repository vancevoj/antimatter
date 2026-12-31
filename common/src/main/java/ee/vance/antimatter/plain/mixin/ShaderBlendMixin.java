package ee.vance.antimatter.plain.mixin;

import com.mojang.blaze3d.shaders.BlendMode;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.plain.NeutralBlend;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A shader file without a word on blending would switch it off here; Antimatter's own leave it as it is. */
@Mixin(ShaderInstance.class)
abstract class ShaderBlendMixin {
    @Shadow @Final @Mutable private BlendMode blend;

    @Inject(method = "<init>(Lnet/minecraft/server/packs/resources/ResourceProvider;Ljava/lang/String;Lcom/mojang/blaze3d/vertex/VertexFormat;)V", at = @At("RETURN"))
    private void antimatter$ownBlend(ResourceProvider files, String name, VertexFormat format, CallbackInfo ci) {
        if (name.startsWith("antimatter")) blend = new NeutralBlend();
    }
}
