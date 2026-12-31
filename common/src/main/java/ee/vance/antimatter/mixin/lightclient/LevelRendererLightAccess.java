package ee.vance.antimatter.mixin.lightclient;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LevelRenderer.class)
public interface LevelRendererLightAccess {
    @Invoker("setSectionDirty")
    void antimatter$setSectionDirty(int sectionX, int sectionY, int sectionZ, boolean reRenderOnMainThread);
}
