package ee.vance.antimatter.mixin.eventdispatch;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.events.ForgeEvents;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = net.minecraftforge.client.ForgeHooksClient.class, remap = false)
abstract class RenderPosts {
    @WrapOperation(method = {"dispatchRenderStage", "drawScreenInternal", "getFieldOfView", "getFieldOfViewModifier", "onCameraSetup", "getFogColor", "onFogRender", "onDrawHighlight", "renderSpecificFirstPersonHand"},
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/eventbus/api/IEventBus;post(Lnet/minecraftforge/eventbus/api/Event;)Z"))
    private static boolean antimatter$post(IEventBus bus, Event event, Operation<Boolean> original) {
        return ForgeEvents.post(bus, event, original);
    }
}
