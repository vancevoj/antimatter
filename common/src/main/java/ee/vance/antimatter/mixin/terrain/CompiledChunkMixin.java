package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.terrain.*;
import net.minecraft.client.renderer.chunk.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CompiledChunk.class)
abstract class CompiledChunkMixin implements Sections.OnCompiled {
    @Unique private Store.Mesh am$mesh;
    @Unique private long am$open;

    @Override public Store.Mesh am$mesh() {
        Store.Mesh m = am$mesh;
        return m != null ? m : (am$mesh = new Store.Mesh());
    }

    @Override public long am$open() { return am$open; }

    @Inject(method = "setVisibility", at = @At("HEAD")) private void am$visibility(SetVisibility v, CallbackInfo ci) { am$open = Sections.open(v); }
}
