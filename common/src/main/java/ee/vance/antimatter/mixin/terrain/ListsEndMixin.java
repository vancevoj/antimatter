package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.modern.ListsEnd;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Before the patches of other mods (a low priority goes in first), so that they already see our lists at the end of the method. */
@Mixin(value = LevelRenderer.class, priority = 500)
abstract class ListsEndMixin {
    @ModifyReturnValue(method = {"prepareChunkRenders", "prepareChunkRendersIndirect"}, at = @At("RETURN"))
    private ChunkSectionsToRender antimatter$ours(ChunkSectionsToRender game) {
        ChunkSectionsToRender ours = ListsEnd.made;
        if (ours == null) return game;
        ListsEnd.made = null;
        return ours;
    }
}
