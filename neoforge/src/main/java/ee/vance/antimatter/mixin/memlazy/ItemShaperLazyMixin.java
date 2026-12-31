package ee.vance.antimatter.mixin.memlazy;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.LazyModels;
import net.minecraft.client.renderer.ItemModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.client.model.RegistryAwareItemModelShaper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * NeoForge's item model shaper looks up every item's model in rebuildCache (which would bake them all). With lazy
 * models it keeps a snapshot that looks each item up on first use, against the model map of this reload.
 */
@Mixin(RegistryAwareItemModelShaper.class)
public abstract class ItemShaperLazyMixin extends ItemModelShaper {
    @Shadow
    @Final
    private Map<Item, ModelResourceLocation> locations;

    @Shadow
    @Final
    private Map<Item, BakedModel> models;

    @Unique
    private volatile LazyModels.ItemSnapshot antimatter$snapshot;

    private ItemShaperLazyMixin(ModelManager manager) {
        super(manager);
    }

    @Inject(method = "rebuildCache", at = @At("HEAD"), cancellable = true)
    private void antimatter$lazyRebuild(CallbackInfo ci) {
        this.antimatter$snapshot = null;
        try {
            LazyModels.ItemSnapshot s = LazyModels.itemSnapshot(this.getModelManager(), this.locations);
            if (s != null) {
                this.antimatter$snapshot = s;
                ci.cancel();
            }
        } catch (Throwable t) {
            this.antimatter$snapshot = null;
            Guard.fail(Feature.MEM_LAZY_MODELS, t);
        }
    }

    @Inject(method = "getItemModel(Lnet/minecraft/world/item/Item;)Lnet/minecraft/client/resources/model/BakedModel;", at = @At("HEAD"), cancellable = true)
    private void antimatter$lazyGet(Item item, CallbackInfoReturnable<BakedModel> cir) {
        LazyModels.ItemSnapshot s = this.antimatter$snapshot;
        if (s == null) {
            return;
        }
        try {
            BakedModel m = s.get(item);
            if (m != null) {
                cir.setReturnValue(m);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_LAZY_MODELS, t);
            throw t;
        }
    }

    @Inject(method = "register", at = @At("RETURN"))
    private void antimatter$lazyRegister(Item item, ModelResourceLocation location, CallbackInfo ci) {
        LazyModels.ItemSnapshot s = this.antimatter$snapshot;
        if (s != null) {
            BakedModel m = this.models.get(item);
            if (m != null) {
                s.resolved.put(item, m);
            } else {
                s.resolved.remove(item);
            }
        }
    }
}
