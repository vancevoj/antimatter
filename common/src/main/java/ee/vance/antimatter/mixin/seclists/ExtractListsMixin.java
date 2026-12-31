package ee.vance.antimatter.mixin.seclists;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.modern.Fog;
import ee.vance.antimatter.modern.SectionDraws;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The walks over all sections in view, for the few that hold block entities and the few that changed, take short lists. */
@Mixin(LevelExtractor.class)
public abstract class ExtractListsMixin {
    @Shadow @Final private LevelRenderer levelRenderer;
    @Shadow private SectionUpdateTracker sectionUpdateTracker;
    @Shadow private ClientLevel level;
    @Shadow @Final private Minecraft minecraft;

    @ModifyExpressionValue(method = "extractVisibleBlockEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> antimatter$withBlocks(ObjectArrayList<SectionRenderDispatcher.RenderSection> all) {
        return SectionDraws.withBlocks(levelRenderer, all);
    }

    /** Land far behind the Nether's fog is not built, but the outline of a glowing entity in it shows through the fog as before. */
    @ModifyReturnValue(method = "isEntityVisible", at = @At("RETURN"))
    private boolean antimatter$glowing(boolean visible, Entity entity, Frustum frustum, double camX, double camY, double camZ, float partialTicks, long fade) {
        return visible || level != null && Fog.waits(SectionPos.asLong(entity.blockPosition())) && minecraft.shouldEntityAppearGlowing(entity)
                && levelRenderer.entityRenderDispatcher().shouldRender(entity, frustum, camX, camY, camZ, partialTicks);
    }

    @ModifyExpressionValue(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> antimatter$changed(ObjectArrayList<SectionRenderDispatcher.RenderSection> all) {
        return SectionDraws.dirty(all, sectionUpdateTracker);
    }
}
