package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Minecraft.class)
abstract class WindowProfile {
    @Redirect(method="createDisplay",at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/Display;create(Lorg/lwjgl/opengl/PixelFormat;)V",remap=false),require=0)
    private void am$context(org.lwjgl.opengl.PixelFormat format) throws org.lwjgl.LWJGLException {
        rip.antimatter.early.GraphicsContext.create(format);
    }
}
