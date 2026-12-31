package ee.vance.antimatter.mixin.oled;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.terrain.Oled;
import ee.vance.antimatter.terrain.OledTask;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.CompletableFuture;

/** A rebuild task carries its section's eviction generation; its meshes are stamped with it while it runs. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
abstract class RebuildTaskOledMixin implements OledTask {
    @Unique
    private int antimatter$gen = -1;

    @Override
    public int antimatter$oledGen() {
        return antimatter$gen;
    }

    @Override
    public void antimatter$oledGen(int gen) {
        antimatter$gen = gen;
    }

    @WrapMethod(method = "doTask")
    private CompletableFuture<?> antimatter$oledGenScope(SectionBufferBuilderPack pack, Operation<CompletableFuture<?>> original) {
        int old = Oled.enterTask(antimatter$gen);
        try {
            return original.call(pack);
        } finally {
            Oled.exitTask(old);
        }
    }
}
