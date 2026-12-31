package ee.vance.antimatter.mixin.sectionindex;

import ee.vance.antimatter.sim.SectionIndex;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The two structural writes to the storage's sorted ID set. No entity movement hooks. */
@Mixin(EntitySectionStorage.class)
public abstract class EntitySectionIndexMixin implements SectionIndex.Provider {
    @Shadow @Final private LongSortedSet sectionIds;
    @Shadow @Final private Class<?> entityClass;
    @Unique private SectionIndex antimatter$index;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$makeIndex(CallbackInfo ci) {
        antimatter$index = SectionIndex.create(this, sectionIds, entityClass);
    }

    @Inject(method = "createSection", at = @At("RETURN"))
    private void antimatter$observeSection(long id, CallbackInfoReturnable<EntitySection<?>> cir) {
        if (antimatter$index == null) return;
        var presence = antimatter$index.presence();
        if (presence != null) presence.attach(id, cir.getReturnValue());
    }

    @Override
    public SectionIndex antimatter$sectionIndex() {
        return antimatter$index;
    }

    // Initial visibility is supplied by a callback. It may query the old set, so invalidate after it returns.
    @Inject(method = "createSection", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/LongSortedSet;add(J)Z", remap = false))
    private void antimatter$adding(long id, CallbackInfoReturnable<?> cir) {
        if (antimatter$index != null) antimatter$index.beforeChange(id);
    }

    @Inject(method = "remove", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/LongSortedSet;remove(J)Z", remap = false))
    private void antimatter$removing(long id, CallbackInfo ci) {
        if (antimatter$index != null) antimatter$index.beforeChange(id);
    }
}
