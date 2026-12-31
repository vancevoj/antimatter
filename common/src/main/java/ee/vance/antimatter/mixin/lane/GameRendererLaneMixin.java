package ee.vance.antimatter.mixin.lane;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.lane.Lane;
import ee.vance.antimatter.lane.LaneHolders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.world.level.GameType;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The renderer reads into one state object and draws from the other. */
@Mixin(GameRenderer.class)
public abstract class GameRendererLaneMixin implements LaneHolders.Read {
    @Shadow @Final @Mutable private GameRenderState gameRenderState;
    @Shadow @Final private Minecraft minecraft;

    @Override
    public void antimatter$readInto(GameRenderState s) {
        gameRenderState = s;
    }

    @ModifyReturnValue(method = "gameRenderState", at = @At("RETURN"))
    private GameRenderState antimatter$asked(GameRenderState own) {
        return Lane.state(own);
    }

    @ModifyExpressionValue(method = {"render", "renderLevel", "render3dHud", "renderItemInHand", "bobHurt", "useImprovedTransparency"},
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, target = "Lnet/minecraft/client/renderer/GameRenderer;gameRenderState:Lnet/minecraft/client/renderer/state/GameRenderState;"))
    private GameRenderState antimatter$drawn(GameRenderState own) {
        return Lane.state(own);
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$alone(CallbackInfo ci) {
        if (!Lane.here()) Lane.alone(minecraft);
    }

    /** Which target that is may change while a picture is drawn (render scale). */
    @Inject(method = "mainRenderTarget", at = @At("HEAD"))
    private void antimatter$target(CallbackInfoReturnable<RenderTarget> ci) {
        Lane.join();
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;shouldRenderBlockOutline()Z"))
    private boolean antimatter$outline(GameRenderer self, Operation<Boolean> original) {
        return Lane.here() ? Lane.outline() : original.call(self);
    }

    @WrapOperation(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;getPlayerMode()Lnet/minecraft/world/level/GameType;"))
    private GameType antimatter$mode(MultiPlayerGameMode self, Operation<GameType> original) {
        return Lane.here() ? Lane.mode() : original.call(self);
    }
}
