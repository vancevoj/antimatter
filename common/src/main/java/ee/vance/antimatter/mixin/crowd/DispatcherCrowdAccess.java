package ee.vance.antimatter.mixin.crowd;

import net.minecraft.client.gui.Font;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** What a second set of entity renderers is made from. */
@Mixin(EntityRenderDispatcher.class)
public interface DispatcherCrowdAccess {
    @Accessor("itemRenderer") ItemRenderer antimatter$items();
    @Accessor("blockRenderDispatcher") BlockRenderDispatcher antimatter$blocks();
    @Accessor("font") Font antimatter$font();
    @Accessor("entityModels") EntityModelSet antimatter$models();
    @Accessor("level") Level antimatter$level();
    @Accessor("shouldRenderShadow") boolean antimatter$shadows();
    @Accessor("renderers") void antimatter$renderers(Map<EntityType<?>, EntityRenderer<?>> all);
    @Accessor("SHADOW_RENDER_TYPE") static RenderType antimatter$shadowType() { throw new AssertionError(); }
}
