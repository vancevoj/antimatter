package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(IntegratedServer.class)
abstract class LocalSession {
    @Redirect(method="startServer",at=@At(value="INVOKE",target="Lnet/minecraft/util/CryptManager;generateKeyPair()Ljava/security/KeyPair;"))
    private java.security.KeyPair am$use() { return rip.antimatter.early.LocalJoin.take(); }
}
