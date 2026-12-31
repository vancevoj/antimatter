package ee.vance.antimatter.mixin.lightcolumn;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Use the renderer that receives this level's marks, including while changing worlds. */
@Mixin(ClientLevel.class)
public interface ClientLevelAccess {
    @Accessor("levelExtractor")
    LevelExtractor antimatter$lightRenderer();
}
