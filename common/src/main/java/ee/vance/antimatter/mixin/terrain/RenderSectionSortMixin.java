package ee.vance.antimatter.mixin.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import ee.vance.antimatter.terrain.SortMemo;
import ee.vance.antimatter.terrain.SortedSection;
import ee.vance.antimatter.terrain.Terrain;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Translucency resorts only when the order can change. Vanilla's resortTransparency is skipped (returning true, so
 * LevelRenderer still counts it toward its 15 per frame and picks the same sections) when the order on the GPU is
 * provably what the new task would sort. Guarded inside Terrain.resortUnneeded (any throwable: vanilla).
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionSortMixin implements SortedSection {
    @Unique
    private volatile SortMemo antimatter$lastSort;

    @Override
    public SortMemo antimatter$lastSort() {
        return antimatter$lastSort;
    }

    @Override
    public void antimatter$lastSort(SortMemo m) {
        antimatter$lastSort = m;
    }

    @WrapMethod(method = "resortTransparency")
    private boolean antimatter$gate(RenderType type, SectionRenderDispatcher dispatcher, Operation<Boolean> original) {
        long t0 = System.nanoTime();
        try {
            if (Terrain.onlyHiddenCopies((SectionRenderDispatcher.RenderSection) (Object) this, type)) {
                return false;
            }
            if (Terrain.resortUnneeded((SectionRenderDispatcher.RenderSection) (Object) this, type, dispatcher)) {
                return true;
            }
            return original.call(type, dispatcher);
        } finally {
            Terrain.resortTimed(System.nanoTime() - t0);
        }
    }
}
