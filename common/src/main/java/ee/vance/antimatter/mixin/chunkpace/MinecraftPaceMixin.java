package ee.vance.antimatter.mixin.chunkpace;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.chunks.ChunkPace;
import ee.vance.antimatter.chunks.ChunkTask;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** chunks.pace, see {@link ChunkPace}. */
@Mixin(Minecraft.class)
abstract class MinecraftPaceMixin {
    @Shadow @Nullable public Screen screen;


    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runAllTasks()V"))
    private void antimatter$frame(Minecraft self, Operation<Void> all) {
        ChunkPace.begin(this.screen instanceof ReceivingLevelScreen || this.screen instanceof LevelLoadingScreen);
        try {
            all.call(self);
        } finally {
            ChunkPace.end();
        }
    }

    @ModifyReturnValue(method = "shouldRun(Ljava/lang/Runnable;)Z", at = @At("RETURN"))
    private boolean antimatter$next(boolean own, Runnable next) {
        return own && !(next instanceof ChunkTask && ChunkPace.enough());
    }

    @WrapOperation(method = "clearLevel(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;dropAllTasks()V"))
    private void antimatter$left(Minecraft self, Operation<Void> drop) {
        drop.call(self);
        ChunkPace.gone();
    }
}
