package ee.vance.antimatter.modern;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.ProjectionType;
import ee.vance.antimatter.core.Feature;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.SpecialModelWrapper;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Items of the hotbar and of menus ({@code gui.atlas}). The game keeps a picture of every resting item. An item that
 * moves (the glint of everything enchanted, animated textures) is drawn anew every frame, each in a render pass with
 * vertex buffers of its own. Here all moving ones of a frame go into one sheet of their own in one pass, two if some are
 * lit as blocks. They stand two slots apart, so nothing that reaches over the edge of its slot gets into another; what
 * is larger than that stays with the game. And an item whose picture depends on nothing but the item keeps its state
 * instead of being put together again for every slot in every frame. Render thread.
 */
public final class GuiItems {
    private static final double REACH = 0.98;
    private static GpuTexture colour, depth;
    private static GpuTextureView colourView, depthView;
    private static int slot, columns = 4, size;
    private static final Map<Object, Integer> PLACES = new HashMap<>();
    private static final List<TrackingItemStackRenderState> MOVING = new ArrayList<>();
    private static SubmitNodeStorage storage;
    private static final PoseStack POSES = new PoseStack();
    private static final Projection PROJECTION = new Projection();
    private static ProjectionMatrixBuffer projection;
    private static long frames, drawn, passes, keptStates, madeStates;

    private GuiItems() {
    }

    // ---------------------------------------------------------------- moving items

    /** Where a moving item will be in our sheet, or null: the game draws it. */
    public static GuiItemAtlas.SlotView place(TrackingItemStackRenderState item, int slotSize) {
        if (!Feature.GUI_ATLAS.on() || !item.isAnimated()) return null;
        AABB b = item.getModelBoundingBox();
        if (!(b.minX >= -REACH && b.minY >= -REACH && b.maxX <= REACH && b.maxY <= REACH)) return null;
        if (MOVING.isEmpty()) sheet(slotSize);
        else if (slotSize != slot) return null;
        Integer at = PLACES.get(item.getModelIdentity());
        if (at == null) {
            if (MOVING.size() == columns * columns) {
                more = true;
                return null;
            }
            PLACES.put(item.getModelIdentity(), at = MOVING.size());
            MOVING.add(item);
        }
        float one = (float) slot / size, u = (at % columns * 2 + 0.5F) * one, v = 1 - (at / columns * 2 + 0.5F) * one;
        return new GuiItemAtlas.SlotView(colourView, u, v, u + one, v - one);
    }

    private static boolean more;

    private static void sheet(int slotSize) {
        int limit = RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSizeForFormat(GpuFormat.RGBA8_UNORM);
        if (more && columns < 16 && columns * 4 * slotSize <= limit) columns *= 2;
        else if (colour != null && slot == slotSize) return;
        more = false;
        close();
        slot = slotSize;
        size = columns * 2 * slot;
        var device = RenderSystem.getDevice();
        colour = device.createTexture("Antimatter moving items", 13, GpuFormat.RGBA8_UNORM, size, size, 1, 1);
        colourView = device.createTextureView(colour);
        depth = device.createTexture("Antimatter moving items depth", 9, GpuFormat.D32_FLOAT, size, size, 1, 1);
        depthView = device.createTextureView(depth);
    }

    private static void close() {
        if (colour == null) return;
        colourView.close();
        colour.close();
        depthView.close();
        depth.close();
        colour = null;
    }

    /** All items of the frame have their places: now they are drawn. */
    public static void draw(FeatureRenderDispatcher dispatcher) {
        if (MOVING.isEmpty()) return;
        try {
            if (storage == null) {
                storage = new SubmitNodeStorage();
                projection = new ProjectionMatrixBuffer("Antimatter moving items");
            }
            PROJECTION.setupOrtho(-1000.0F, 1000.0F, size, size, true);
            RenderSystem.setProjectionMatrix(projection.getBuffer(PROJECTION), ProjectionType.ORTHOGRAPHIC);
            int high = ((MOVING.size() - 1) / columns + 1) * 2 * slot;
            boolean first = true;
            for (int kind = 0; kind < 2; kind++) {
                boolean blocks = kind == 1, any = false;
                for (int i = 0; i < MOVING.size(); i++) {
                    TrackingItemStackRenderState item = MOVING.get(i);
                    if (item.usesBlockLight() != blocks) continue;
                    any = true;
                    POSES.pushPose();
                    POSES.translate((i % columns * 2 + 1.0F) * slot, (i / columns * 2 + 1.0F) * slot, 0.0F);
                    POSES.scale(slot, -slot, slot);
                    item.submit(POSES, storage, 15728880, OverlayTexture.NO_OVERLAY, 0);
                    POSES.popPose();
                }
                if (!any) continue;
                Minecraft.getInstance().gameRenderer.lighting().setupFor(blocks ? Lighting.Entry.ITEMS_3D : Lighting.Entry.ITEMS_FLAT);
                try (FeatureRenderDispatcher.PreparedFrame frame = dispatcher.prepareFrame(storage);
                     RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Moving items", RenderPassLayouts.COLOR_DEPTH, colourView, first ? Optional.of(GuiRenderer.CLEAR_COLOR) : Optional.empty(),
                             depthView, first ? OptionalDouble.of(0.0) : OptionalDouble.empty(), new RenderPass.RenderArea(0, size - high, size, high))) {
                    RenderSystem.bindDefaultUniforms(pass);
                    FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                }
                first = false;
                passes++;
            }
            frames++;
            drawn += MOVING.size();
        } finally {
            PLACES.clear();
            MOVING.clear();
        }
    }

    // ---------------------------------------------------------------- resting states

    /** What one item model looks like in a slot: without foil, with foil, with the foil of compasses and clocks. */
    private static final class Look {
        final ItemModel model;
        final CuboidItemModelWrapper tinted;
        final boolean simple;
        final TrackingItemStackRenderState[] states = new TrackingItemStackRenderState[3];
        final IntList[] tints = new IntList[3];

        Look(ItemModel model) {
            this.model = model;
            tinted = model instanceof CuboidItemModelWrapper c && !c.tints.isEmpty() ? c : null;
            simple = model.getClass() == CuboidItemModelWrapper.class || model.getClass() == SpecialModelWrapper.class && ((SpecialModelWrapper<?>) model).specialRenderer instanceof NoDataSpecialModelRenderer;
        }
    }

    private static final Map<Identifier, Look> LOOKS = new HashMap<>();
    private static TrackingItemStackRenderState last;

    /** The kept state of an item for a slot, or null when the game has to work it out. */
    public static TrackingItemStackRenderState state(ItemStack stack, LivingEntity owner, Level level, int seed) {
        last = null;
        if (!Feature.GUI_ATLAS.on() || !RenderSystem.isOnRenderThread()) return null;
        Identifier id = stack.get(DataComponents.ITEM_MODEL);
        if (id == null) return null;
        ItemModel model = Minecraft.getInstance().getModelManager().getItemModel(id);
        Look look = LOOKS.get(id);
        if (look == null || look.model != model) LOOKS.put(id, look = new Look(model));
        if (!look.simple) return null;
        int foil = !stack.hasFoil() ? 0 : look.model instanceof CuboidItemModelWrapper && (stack.is(ItemTags.COMPASSES) || stack.is(Items.CLOCK)) ? 2 : 1;
        TrackingItemStackRenderState s = look.states[foil];
        IntList tints = null;
        if (look.tinted != null) {
            tints = new IntArrayList(look.tinted.tints.size());
            for (var t : look.tinted.tints) tints.add(t.calculate(stack, level instanceof ClientLevel c ? c : null, owner));
            if (s != null && !tints.equals(look.tints[foil])) s = null;
        }
        if (s == null) {
            s = new TrackingItemStackRenderState();
            Minecraft.getInstance().getItemModelResolver().updateForTopItem(s, stack, ItemDisplayContext.GUI, level, owner, seed);
            look.states[foil] = s;
            look.tints[foil] = tints;
            madeStates++;
        } else {
            keptStates++;
        }
        return last = s;
    }

    /** Whether this state came from {@link #state} just now: it is complete. */
    public static boolean complete(Object state) {
        return state == last && last != null;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Items in slots: %s, %.1f moving ones a frame in %.1f passes (%d frames), states %d kept and %d made", Feature.GUI_ATLAS.on() ? "on" : "off", (double) drawn / Math.max(1, frames), (double) passes / Math.max(1, frames), frames, keptStates, madeStates);
    }
}
