package ee.vance.antimatter.mixin.joinexit;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.LevelLoadStatusManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientPacketListener.class)
public interface ClientPacketListenerExitAccessor {
    @Accessor("levelLoadStatusManager")
    LevelLoadStatusManager antimatter$levelLoadStatusManager();
}
