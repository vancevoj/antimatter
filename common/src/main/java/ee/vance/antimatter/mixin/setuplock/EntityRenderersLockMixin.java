package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.client.renderer.entity.EntityRenderers;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code EntityRenderers}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(EntityRenderers.class)
public abstract class EntityRenderersLockMixin {
    @WrapMethod(method = "register(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V", require = 0)
    private static void antimatter$lock(net.minecraft.world.entity.EntityType<?> type, net.minecraft.client.renderer.entity.EntityRendererProvider<?> provider, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.ENTITY_RENDERERS);
        try {
            original.call(type, provider);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
