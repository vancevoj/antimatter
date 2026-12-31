package ee.vance.antimatter.mixin.lane;

import ee.vance.antimatter.lane.Lane;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.objectweb.asm.Opcodes;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Both halves look textures up; whoever adds or removes one waits first. */
@Mixin(TextureManager.class)
public abstract class TexturesLaneMixin {
    @Shadow @Final @Mutable private Map<Identifier, ?> byPath;

    @Inject(method = "<init>", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, target = "Lnet/minecraft/client/renderer/texture/TextureManager;resourceManager:Lnet/minecraft/server/packs/resources/ResourceManager;"))
    private void antimatter$both(ResourceManager r, CallbackInfo ci) {
        byPath = new ConcurrentHashMap<>();
    }

    @Inject(method = {"registerProvider", "release", "close"}, at = @At("HEAD"))
    private void antimatter$join(CallbackInfo ci) {
        Lane.join();
    }
}
