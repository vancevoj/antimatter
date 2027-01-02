package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.nio.ByteBuffer;

@Mixin(VertexBuffer.class)
abstract class UnchangedUpload {
    @Unique private byte[] am$last;

    @Inject(method="bufferData",at=@At("HEAD"),cancellable=true)
    private void am$reuse(ByteBuffer data,CallbackInfo ci) {
        if (!Feature.SAME_BYTES.on() || data.position()!=0 || data.remaining()>65536) {
            am$last=null;
            return;
        }
        if (am$last!=null && ByteBuffer.wrap(am$last).equals(data)) { ci.cancel(); return; }
        if (am$last==null || am$last.length!=data.remaining()) am$last=new byte[data.remaining()];
        data.duplicate().get(am$last);
    }
}
