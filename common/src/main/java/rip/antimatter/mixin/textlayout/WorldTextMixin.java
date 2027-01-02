package rip.antimatter.mixin.textlayout;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import rip.antimatter.modern.TextCache;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

/** text.layout: signs and name tags from finished layouts (see {@link TextCache}). */
@Mixin(TextFeatureRenderer.class)
abstract class WorldTextMixin extends RenderTypeFeatureRenderer<TextFeatureRenderer.Submit> implements TextCache.Into {
    @Override
    public VertexConsumer antimatter$into(RenderType type) {
        return getVertexBuilder(type);
    }

    @WrapMethod(method = "buildGroup")
    private void antimatter$kept(FeatureFrameContext context, List<TextFeatureRenderer.Submit> texts, Operation<Void> game) {
        if (!TextCache.on()) {
            game.call(context, texts);
            return;
        }
        TextCache.group(context.font());
        int n = texts.size(), from = 0; // texts the game draws itself go to it in stretches, in their order
        for (int i = 0; i < n; i++) {
            TextFeatureRenderer.Submit s = texts.get(i);
            TextCache.Layout l = TextCache.find(context.font(), s);
            if (l == null) continue;
            if (from < i) {
                game.call(context, texts.subList(from, i));
            }
            TextCache.draw(l, s, this);
            from = i + 1;
        }
        if (from < n) game.call(context, texts.subList(from, n));
    }
}
