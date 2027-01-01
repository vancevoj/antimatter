package ee.vance.antimatter.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * What an item model needs before its icon may be cached, computed once per (resolved model, item).
 *
 * <p>STATIC: a plain baked model whose quads, render passes and render types depend only on the model and the item,
 * drawn with render types whose shaders read nothing but the uniforms the atlas key covers. The picture is then a pure
 * function of (model, item, tint colours, lighting class), so one pixel-checked capture proves it.
 *
 * <p>OPAQUE: a custom renderer (BEWLR / {@code IClientItemExtensions}) or a model class that may vary its passes or
 * render types per stack. Keyed on the whole stack and accepted only after two equal samples taken apart in time,
 * then re-checked with back-off.
 *
 * <p>NEVER: animated sprites or render types we do not know. Always vanilla.
 */
final class ModelInfo {
    enum Kind { STATIC, OPAQUE, NEVER }

    private static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST,
            Direction.EAST, null};
    private static final ModelResourceLocation TRIDENT = ModelResourceLocation.inventory(ResourceLocation.withDefaultNamespace("trident"));
    private static final ModelResourceLocation SPYGLASS = ModelResourceLocation.inventory(ResourceLocation.withDefaultNamespace("spyglass"));
    private static final int[] NO_TINTS = new int[0];

    private static Set<RenderType> known;
    private static final IdentityHashMap<TextureAtlasSprite, Boolean> ANIMATED = new IdentityHashMap<>();
    private static final IdentityHashMap<BakedModel, ModelInfo> CACHE = new IdentityHashMap<>();

    final Item item;
    final Kind kind;
    final GuiStats.Fallback never;
    final boolean blockLight;
    final boolean gui3d;
    final int[] tintIndices;
    /** Some pass drew with a transparency shard, so vanilla leaves the default blend function behind. */
    final boolean translucent;
    /** Another item that shares this model. */
    ModelInfo nextForItem;

    private ModelInfo(Item item, Kind kind, GuiStats.Fallback never, boolean blockLight, boolean gui3d, int[] tintIndices,
                      boolean translucent) {
        this.item = item;
        this.kind = kind;
        this.never = never;
        this.blockLight = blockLight;
        this.gui3d = gui3d;
        this.tintIndices = tintIndices;
        this.translucent = translucent;
    }

    static void clear() {
        CACHE.clear();
        ANIMATED.clear();
        known = null;
    }

    static int size() {
        return CACHE.size();
    }

    static ModelInfo of(BakedModel model, ItemStack stack) {
        Item item = stack.getItem();
        ModelInfo head = CACHE.get(model);
        for (ModelInfo m = head; m != null; m = m.nextForItem) {
            if (m.item == item) {
                return m;
            }
        }
        if (CACHE.size() > 65_536) {
            CACHE.clear();
            head = null;
        }
        ModelInfo info = analyze(model, stack);
        info.nextForItem = head;
        CACHE.put(model, info);
        return info;
    }

    private static Set<RenderType> known() {
        if (known == null) {
            ResourceLocation blocks = TextureAtlas.LOCATION_BLOCKS;
            Set<RenderType> s = Collections.newSetFromMap(new IdentityHashMap<>());
            s.add(Sheets.solidBlockSheet());
            s.add(Sheets.cutoutBlockSheet());
            s.add(Sheets.translucentCullBlockSheet());
            s.add(RenderType.entitySolid(blocks));
            s.add(RenderType.entityCutout(blocks));
            s.add(RenderType.entityCutoutNoCull(blocks));
            s.add(RenderType.entityTranslucent(blocks));
            s.add(RenderType.entityTranslucentCull(blocks));
            s.add(RenderType.entitySmoothCutout(blocks));
            s.add(NeoForgeRenderTypes.ITEM_LAYERED_SOLID.get());
            s.add(NeoForgeRenderTypes.ITEM_LAYERED_CUTOUT.get());
            s.add(NeoForgeRenderTypes.ITEM_LAYERED_CUTOUT_MIPPED.get());
            s.add(NeoForgeRenderTypes.ITEM_LAYERED_TRANSLUCENT.get());
            s.add(NeoForgeRenderTypes.ITEM_UNSORTED_TRANSLUCENT.get());
            s.add(NeoForgeRenderTypes.ITEM_UNLIT_TRANSLUCENT.get());
            s.add(NeoForgeRenderTypes.ITEM_UNSORTED_UNLIT_TRANSLUCENT.get());
            // Deliberately absent: Sheets.translucentItemSheet() and itemEntityTranslucentCull, whose output target is
            // the item entity target under Fabulous graphics (vanilla then draws them somewhere other than the menu).
            known = s;
        }
        return known;
    }

    private static boolean translucentType(RenderType t) {
        return t == Sheets.translucentCullBlockSheet() || t == RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS)
                || t == NeoForgeRenderTypes.ITEM_LAYERED_TRANSLUCENT.get() || t == NeoForgeRenderTypes.ITEM_UNSORTED_TRANSLUCENT.get()
                || t == NeoForgeRenderTypes.ITEM_UNLIT_TRANSLUCENT.get() || t == NeoForgeRenderTypes.ITEM_UNSORTED_UNLIT_TRANSLUCENT.get();
    }

    private static boolean animated(TextureAtlasSprite sprite) {
        Boolean b = ANIMATED.get(sprite);
        if (b == null) {
            b = sprite.contents().createTicker() != null;
            ANIMATED.put(sprite, b);
        }
        return b;
    }

    private static ModelInfo analyze(BakedModel model, ItemStack stack) {
        Item item = stack.getItem();
        boolean blockLight = model.usesBlockLight();
        boolean gui3d = model.isGui3d();
        ItemRenderer ir = Minecraft.getInstance().getItemRenderer();
        // Same GUI model swap as ItemRenderer.render.
        BakedModel m = model;
        if (stack.is(Items.TRIDENT)) {
            m = ir.getItemModelShaper().getModelManager().getModel(TRIDENT);
        } else if (stack.is(Items.SPYGLASS)) {
            m = ir.getItemModelShaper().getModelManager().getModel(SPYGLASS);
        }
        BakedModel t = m.antimatter$applyTransform(ItemDisplayContext.GUI, new PoseStack(), false);
        if (t.isCustomRenderer()) {
            return new ModelInfo(item, Kind.OPAQUE, null, blockLight, gui3d, NO_TINTS, false);
        }
        boolean plain = t.getClass() == SimpleBakedModel.class;
        List<BakedModel> passes = t.antimatter$getRenderPasses(stack, true);
        int[] tints = new int[4];
        int tintCount = 0;
        boolean translucent = false;
        RandomSource rand = RandomSource.create();
        for (BakedModel pass : passes) {
            for (RenderType type : pass.getRenderTypes(stack, true)) {
                if (!known().contains(type)) {
                    return new ModelInfo(item, Kind.NEVER, GuiStats.Fallback.RENDER_TYPE, blockLight, gui3d, NO_TINTS, false);
                }
                translucent |= translucentType(type);
            }
            for (Direction side : SIDES) {
                rand.setSeed(42L);
                for (BakedQuad q : pass.getQuads(null, side, rand)) {
                    if (animated(q.getSprite())) {
                        return new ModelInfo(item, Kind.NEVER, GuiStats.Fallback.ANIMATED, blockLight, gui3d, NO_TINTS, false);
                    }
                    if (q.isTinted()) {
                        int idx = q.getTintIndex();
                        boolean seen = false;
                        for (int k = 0; k < tintCount; k++) {
                            seen |= tints[k] == idx;
                        }
                        if (!seen) {
                            if (tintCount == tints.length) {
                                tints = java.util.Arrays.copyOf(tints, tintCount * 2);
                            }
                            tints[tintCount++] = idx;
                        }
                    }
                }
            }
        }
        int[] exact = tintCount == 0 ? NO_TINTS : java.util.Arrays.copyOf(tints, tintCount);
        return new ModelInfo(item, plain ? Kind.STATIC : Kind.OPAQUE, null, blockLight, gui3d, exact, translucent);
    }
}
