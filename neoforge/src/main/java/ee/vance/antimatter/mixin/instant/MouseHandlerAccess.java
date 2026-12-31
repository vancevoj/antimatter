package ee.vance.antimatter.mixin.instant;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MouseHandler.class)
public interface MouseHandlerAccess {
    @Accessor("xpos")
    void antimatter$setX(double x);

    @Accessor("ypos")
    void antimatter$setY(double y);
}
