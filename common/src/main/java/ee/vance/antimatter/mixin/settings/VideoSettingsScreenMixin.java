package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.ParentScreen;
import ee.vance.antimatter.client.VersionLine;
import ee.vance.antimatter.client.VideoList;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Keep the vanilla screen, its graphics warnings, mode switching and save behavior. */
@Mixin(VideoSettingsScreen.class)
public abstract class VideoSettingsScreenMixin extends OptionsSubScreen implements ParentScreen {
    @Unique private LinearLayout antimatter$header;

    protected VideoSettingsScreenMixin(Screen parent, Options options, Component title) {
        super(parent, options, title);
    }

    @Override
    protected void addTitle() {
        layout.setHeaderHeight(51);
        antimatter$header = layout.addToHeader(LinearLayout.vertical().spacing(5));
    }

    @Override
    protected void addContents() {
        VideoList video = layout.addToContents(new VideoList(minecraft, width, this, antimatter$header));
        list = video;
        addOptions();
        video.finish();
    }

    @Override
    public Screen antimatter$lastScreen() {
        return lastScreen;
    }

    /** Only Done: what the other button did is what High FPS does. Shader Packs stands on the first page. */
    @Override
    protected void addFooter() {
        layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).width(150).build());
    }

    @Override
    protected void repositionElements() {
        super.repositionElements();
        if (list instanceof VideoList video) video.refresh();
    }

    @Override
    public void tick() {
        super.tick();
        if (list instanceof VideoList video) video.checkLiveOptions();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.pose().pushPose();
        g.pose().translate(4, height - 9, 0);
        g.pose().scale(VersionLine.SIZE, VersionLine.SIZE, 1);
        g.drawString(font, VersionLine.own(), 0, 0, VersionLine.COLOR, false);
        g.pose().popPose();
    }
}
