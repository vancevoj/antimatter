package ee.vance.antimatter.mixin.lightcolumn;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.light.LightColumn;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The previous mark belongs to this invocation only. A new layer, packet or nested call starts empty. */
@Mixin(ClientPacketListener.class)
public abstract class LightColumnMixin {
    @WrapOperation(method = {"readSectionList", "enableChunkLight"}, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;setSectionDirtyWithNeighbors(III)V"))
    private void antimatter$lightColumn(ClientLevel level, int x, int y, int z, Operation<Void> original,
                                        @Share("lightColumn") LocalRef<LightColumn> previous) {
        if (Feature.LIGHT_PACKET_MARKS.on() && !Feature.LIGHT_REMESH.onAtStart()) {
            try {
                LightColumn column = previous.get();
                if (column == null) {
                    previous.set(LightColumn.begin(level, x, y, z));
                } else if (column.extend(level, x, y, z)) {
                    return;
                }
            } catch (Throwable t) {
                Guard.fail(Feature.LIGHT_PACKET_MARKS, t);
            }
        }
        original.call(level, x, y, z);
    }
}
