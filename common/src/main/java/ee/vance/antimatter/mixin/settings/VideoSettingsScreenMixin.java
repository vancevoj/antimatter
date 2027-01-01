package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.client.ParentScreen;
import ee.vance.antimatter.client.VersionLine;
import ee.vance.antimatter.client.VideoList;
import ee.vance.antimatter.early.VideoTabs;
import ee.vance.antimatter.plain.Line;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep the vanilla screen, its options, graphics warnings, mode switching and save behavior; only the list and its header are ours. */
@Mixin(VideoSettingsScreen.class)
public abstract class VideoSettingsScreenMixin extends OptionsSubScreen implements ParentScreen {
    @Shadow private OptionsList list;
    /** What the page showed before the window changed its size, which builds this screen again. */
    @Unique private VideoTabs.View antimatter$before;

    protected VideoSettingsScreenMixin(Screen parent, Options options, Component title) {
        super(parent, options, title);
    }

    @Inject(method = "init", at = @At("HEAD"))
    private void antimatter$remember(CallbackInfo ci) {
        antimatter$before = list instanceof VideoList video ? video.view() : null;
    }

    @WrapOperation(method = "init", at = @At(value = "NEW",
            target = "(Lnet/minecraft/client/Minecraft;IIIII)Lnet/minecraft/client/gui/components/OptionsList;"))
    private OptionsList antimatter$list(Minecraft mc, int width, int height, int top, int bottom, int row, Operation<OptionsList> vanilla) {
        Line header = Line.vertical().spacing(5);
        VideoList video = new VideoList(mc, width, this, header);
        header.place(width / 2 - header.width() / 2, 4);
        header.each(this::addRenderableWidget);
        return video;
    }

    /** The game's own Done in the middle. */
    @WrapOperation(method = "init", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/options/VideoSettingsScreen;addRenderableWidget(Lnet/minecraft/client/gui/components/events/GuiEventListener;)Lnet/minecraft/client/gui/components/events/GuiEventListener;"))
    private GuiEventListener antimatter$footer(VideoSettingsScreen self, GuiEventListener done, Operation<GuiEventListener> vanilla) {
        if (list instanceof VideoList video) {
            video.finish();
            if (antimatter$before != null) video.restore(antimatter$before);
        }
        if (done instanceof AbstractWidget button) {
            button.setWidth(150);
            button.setX(width / 2 - 75);
            button.setY(height - 26);
        }
        return vanilla.call(self, done);
    }

    /** The title is part of the header, so the game's own one is not drawn over it. */
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void antimatter$render(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (!(list instanceof VideoList)) return;
        renderBackground(g);
        list.render(g, mouseX, mouseY, partialTick);
        super.render(g, mouseX, mouseY, partialTick);
        g.pose().pushPose();
        g.pose().translate(4, height - 9, 0);
        g.pose().scale(VersionLine.SIZE, VersionLine.SIZE, 1);
        g.drawString(font, VersionLine.own(), 0, 0, VersionLine.COLOR, false);
        g.pose().popPose();
        ci.cancel();
    }

    @Override
    public Screen antimatter$lastScreen() {
        return lastScreen;
    }

    @Override
    public void tick() {
        super.tick();
        if (list instanceof VideoList video) video.checkLiveOptions();
    }
}
