package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.terrain.Sections;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumWorldBlockLayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import java.util.List;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @Inject(method = "setupTerrain", at = @At("HEAD"), cancellable = true)
    private void am$setup(Entity e, double partial, ICamera camera, int frame, boolean spectator, CallbackInfo ci) {
        Sections.begin((RenderGlobal) (Object) this);
        if (!Sections.on()) return;
        if (Sections.setup((RenderGlobal) (Object) this, e, partial, camera, frame, spectator)) ci.cancel();
    }

    @Redirect(method = "renderEntities", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderInfos:Ljava/util/List;", opcode = Opcodes.GETFIELD, ordinal = 0))
    private List<RenderGlobal.ContainerLocalRenderInformation> am$mobs(RenderGlobal g) { return Sections.on() && Feature.WALK.on() ? Sections.withMobs(g) : g.renderInfos; }

    @Redirect(method = "renderEntities", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderInfos:Ljava/util/List;", opcode = Opcodes.GETFIELD, ordinal = 1))
    private List<RenderGlobal.ContainerLocalRenderInformation> am$tiles(RenderGlobal g) { return Sections.on() && Feature.WALK.on() && Feature.ENTITY_CULL.on() ? Sections.withTiles(g) : g.renderInfos; }

    @Inject(method = "renderBlockLayer(Lnet/minecraft/util/EnumWorldBlockLayer;DILnet/minecraft/entity/Entity;)I", at = @At("HEAD"), cancellable = true)
    private void am$layer(EnumWorldBlockLayer layer, double partial, int pass, Entity e, CallbackInfoReturnable<Integer> ci) {
        if (Sections.on()) ci.setReturnValue(Sections.draw((RenderGlobal) (Object) this, layer, partial, e));
    }
}
