package ee.vance.antimatter.mixin.textlayout;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.modern.TextCache;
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
        boolean free = currentGroup.canReorder;
        int n = texts.size(), from = 0; // texts the game draws itself go to it in stretches, in their order
        for (int i = 0; i < n; i++) {
            TextFeatureRenderer.Submit s = texts.get(i);
            TextCache.Layout l = TextCache.find(context.font(), s);
            if (l == null) continue;
            if (from < i) {
                TextCache.flush(this);
                game.call(context, texts.subList(from, i));
            }
            if (free) TextCache.note(l, s);
            else TextCache.draw(l, s, this);
            from = i + 1;
        }
        TextCache.flush(this);
        if (from < n) game.call(context, texts.subList(from, n));
    }
}
