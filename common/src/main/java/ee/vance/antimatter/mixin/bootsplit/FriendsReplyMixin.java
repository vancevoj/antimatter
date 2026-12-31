package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.Replies;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The friends list is off until the account's permissions are known, then it is what they say (see {@link Replies}). */
@Mixin(PlayerSocialManager.class)
abstract class FriendsReplyMixin {
    @Shadow private boolean friendListEnabled;
    @Shadow private boolean allowFriendRequests;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;friendsEnabled()Z"))
    private boolean antimatter$list(Minecraft mc, Operation<Boolean> own) {
        if (!Replies.unknown(mc)) return own.call(mc);
        Replies.later(mc, () -> {
            friendListEnabled = own.call(mc);
            allowFriendRequests = mc.allowFriendRequests();
            if (friendListEnabled) mc.remoteFriendListUpdateHandler.start();
        });
        return false;
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;allowFriendRequests()Z"))
    private boolean antimatter$requests(Minecraft mc, Operation<Boolean> own) {
        return !Replies.unknown(mc) && own.call(mc);
    }
}
