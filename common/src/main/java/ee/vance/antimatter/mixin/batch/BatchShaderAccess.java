package ee.vance.antimatter.mixin.batch;

import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** The shader's sampler table, so a flush in the middle of someone's apply() can put it back. */
@Mixin(ShaderInstance.class)
public interface BatchShaderAccess {
    @Accessor("samplerMap")
    Map<String, Object> antimatter$samplerMap();
}
