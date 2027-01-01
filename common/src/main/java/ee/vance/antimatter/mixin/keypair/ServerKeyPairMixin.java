package ee.vance.antimatter.mixin.keypair;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.join.KeyPairs;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Crypt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.security.KeyPair;

/** join.keyPair: the server start takes a key pair made ahead (see {@link KeyPairs}). */
@Mixin(MinecraftServer.class)
public abstract class ServerKeyPairMixin {
    @WrapOperation(method = "initializeKeyPair", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Crypt;generateKeyPair()Ljava/security/KeyPair;"))
    private KeyPair antimatter$keyPair(Operation<KeyPair> original) {
        return KeyPairs.take(original);
    }
}
