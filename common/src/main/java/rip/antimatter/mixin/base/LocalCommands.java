package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.entity.EntityPlayerSP;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.probe.Timeline;
import net.minecraft.client.Minecraft;
import net.minecraft.util.text.TextComponentString;

@Mixin(EntityPlayerSP.class)
abstract class LocalCommands {
    @Inject(method="sendChatMessage",at=@At("HEAD"),cancellable=true)
    private void am$report(String line,CallbackInfo ci) {
        if (!line.regionMatches(true,0,"/antimatter ",0,12)) return;
        java.util.List<String> rows = Timeline.report(line);
        if (rows==null) return;
        ci.cancel();
        for(String text:rows) Minecraft.getMinecraft().ingameGUI.getChatGUI().printChatMessage(new TextComponentString(text));
    }
}
