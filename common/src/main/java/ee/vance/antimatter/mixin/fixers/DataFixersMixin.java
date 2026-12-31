package ee.vance.antimatter.mixin.fixers;

import com.mojang.datafixers.DSL;
import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.DataFixerBuilder;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.memory.Fixers;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.filefix.FileFixerUpper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** The converters for old data are made by {@link Fixers} when old data is read, not at the start. */
@Mixin(DataFixers.class)
public abstract class DataFixersMixin {
    @Redirect(method = "<clinit>", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/datafix/DataFixers;addFixers(Lcom/mojang/datafixers/DataFixerBuilder;Lnet/minecraft/util/filefix/FileFixerUpper$Builder;)V"))
    private static void antimatter$later(DataFixerBuilder data, FileFixerUpper.Builder files) {
        if (!Feature.MEM_FIXERS.on()) DataFixers.addFixers(data, files);
    }

    @Inject(method = "getDataFixer", at = @At("HEAD"), cancellable = true)
    private static void antimatter$data(CallbackInfoReturnable<DataFixer> cir) {
        if (Feature.MEM_FIXERS.on()) cir.setReturnValue(Fixers.data());
    }

    @Inject(method = "getFileFixer", at = @At("HEAD"), cancellable = true)
    private static void antimatter$files(CallbackInfoReturnable<FileFixerUpper> cir) {
        if (Feature.MEM_FIXERS.on()) cir.setReturnValue(Fixers.files());
    }

    @Inject(method = "optimize", at = @At("HEAD"), cancellable = true)
    private static void antimatter$optimize(Set<DSL.TypeReference> types, CallbackInfoReturnable<CompletableFuture<?>> cir) {
        if (Feature.MEM_FIXERS.on()) cir.setReturnValue(CompletableFuture.completedFuture(null));
    }
}
