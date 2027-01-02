package rip.antimatter.mixin.settings;

import rip.antimatter.client.ParentScreen;
import rip.antimatter.client.VersionLine;
import rip.antimatter.client.VideoList;
import rip.antimatter.early.VideoTabs;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep the game's screen, its graphics warnings, monitor changes and save behavior. Only the header, list and footer are ours. */
@Mixin(VideoSettingsScreen.class)
abstract class VideoSettingsScreenMixin extends OptionsSubScreen implements ParentScreen {
    @Unique private LinearLayout antimatter$header;
    /** The page that was open, for the same place after a new window size or monitor. */
    @Unique private VideoTabs.View antimatter$view;

    protected VideoSettingsScreenMixin(Screen parent, Options options, Component title) {
        super(parent, options, title);
    }

    @Inject(method = "addTitle", at = @At("HEAD"), cancellable = true)
    private void antimatter$title(CallbackInfo ci) {
        layout.setHeaderHeight(51);
        antimatter$header = layout.addToHeader(LinearLayout.vertical().spacing(5));
        ci.cancel();
    }

    @Override
    protected void addContents() {
        if (list instanceof VideoList old) antimatter$view = old.view();
        VideoList video = layout.addToContents(new VideoList(minecraft, width, this, antimatter$header));
        list = video;
        addOptions();
        video.finish();
        if (antimatter$view != null) video.restore(antimatter$view);
    }

    /** Only Done: what the other button did is what High FPS does. Shader Packs stands on the first page. */
    @Override
    protected void addFooter() {
        layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).width(150).build());
    }

    @Override
    public Screen antimatter$lastScreen() {
        return lastScreen;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
        super.extractRenderState(g, mx, my, partial);
        g.pose().pushMatrix().translate(4, height - 9).scale(VersionLine.SIZE);
        g.text(font, VersionLine.own(), 0, 0, VersionLine.COLOR, false);
        g.pose().popMatrix();
    }

    /** The game writes "restart required" into its own header, which is not shown: ours says it (VideoList.refresh). */
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;isRestartRequiredToApplyVideoSettings()Z"))
    private boolean antimatter$ownHeader(Options options) {
        return false;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void antimatter$live(CallbackInfo ci) {
        if (list instanceof VideoList video) video.refresh();
    }
}
