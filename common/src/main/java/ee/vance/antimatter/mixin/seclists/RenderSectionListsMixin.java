package ee.vance.antimatter.mixin.seclists;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.frame.SectionLists;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The two flags {@link SectionLists} keeps per section: the dirty flag (vanilla's own field, flips reported) and whether
 * the published mesh lists block entities (read where the mesh is published or reset). Always on while the group is
 * loaded, so the flags stay right while the feature is switched.
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class RenderSectionListsMixin implements SectionLists.Flags {
    @Shadow
    private boolean dirty;
    @Shadow
    @Final
    public AtomicReference<SectionRenderDispatcher.CompiledSection> compiled;
    @Unique
    private boolean antimatter$be;

    @Override
    public boolean antimatter$dirtyNow() {
        return dirty;
    }

    @Override
    public boolean antimatter$hasBe() {
        return antimatter$be;
    }

    @Override
    public void antimatter$meshPublished() {
        SectionRenderDispatcher.CompiledSection c = compiled.get();
        if (c == null || c.getClass() != SectionRenderDispatcher.CompiledSection.class
                && c != SectionRenderDispatcher.CompiledSection.UNCOMPILED && c != SectionRenderDispatcher.CompiledSection.EMPTY) {
            SectionLists.customMesh();
            return;
        }
        var entities = c.getRenderableBlockEntities();
        if (entities == null || entities.getClass() != ArrayList.class) {
            SectionLists.customMesh();
            return;
        }
        antimatter$be = !entities.isEmpty();
        SectionLists.meshChanged();
    }

    /** Observe the final flag even if another mod cancels an injected body. Nested calls get independent snapshots. */
    @WrapMethod(method = "setDirty")
    private void antimatter$setDirty(boolean player, Operation<Void> original) {
        boolean before = dirty;
        try {
            original.call(player);
        } finally {
            if (before != dirty) {
                SectionLists.dirtyChanged();
            }
        }
    }

    @WrapMethod(method = "setNotDirty")
    private void antimatter$setNotDirty(Operation<Void> original) {
        boolean before = dirty;
        try {
            original.call();
        } finally {
            if (before != dirty) {
                SectionLists.dirtyChanged();
            }
        }
    }

    @Inject(method = "reset", at = @At("RETURN"))
    private void antimatter$reset(CallbackInfo ci) {
        antimatter$meshPublished();
        SectionLists.dirtyChanged();
    }

    @Inject(method = "setCompiled", at = @At("RETURN"))
    private void antimatter$published(CallbackInfo ci) {
        antimatter$meshPublished();
    }
}
