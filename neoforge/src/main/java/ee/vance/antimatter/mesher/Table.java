package ee.vance.antimatter.mesher;

import ee.vance.antimatter.platform.Seam;
import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.shapes.Shapes;
import org.joml.Vector3fc;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything about block states and their models that stays the same until the game makes a new section compiler (other
 * resources, another graphics option). States are looked at when they first turn up in a section and get small numbers
 * in that order, so the few hundred a world really uses lie next to each other.
 */
public final class Table {
    private static final int BLOCK = 256;

    final SectionCompiler game;
    final boolean smooth;
    volatile Info[] infos = new Info[512];
    private int count;
    /** By the game's own number of a state, null while unknown. For sections with too many states for a palette. */
    private volatile Info[] byGameId = new Info[0];

    private final Map<BakedQuad, Integer> quads = new HashMap<>();
    private final Map<BlockStateModelPart, Part> parts = new IdentityHashMap<>(), solidParts = new IdentityHashMap<>();
    /** Owns the memory of the quad records; gone together with this table. */
    private volatile ByteBuffer[] memory = new ByteBuffer[0];
    private volatile long[] address = new long[0];
    volatile int quadCount;
    private final Map<Fluid, FluidLook> fluids = new HashMap<>();
    /** The states of this table, for when another table took their place in the states themselves. */
    private final Map<BlockState, Info> known = new IdentityHashMap<>();
    /** What the game shows for a fluid. */
    record FluidLook(FluidModel model, Tints.Source tint) {
    }

    Table(SectionCompiler game) {
        this.game = game;
        this.smooth = game.ambientOcclusion;
        infos[0] = null; // number 0 is never used: a cell of zero means nothing was read
        count = 1;
        // States name their entry of the last table. Those that never turn up again would keep that table alive, and with it all models of before the reload.
        for (BlockState s : Block.BLOCK_STATE_REGISTRY) s.antimatter$mesh = null;
    }

    Info info(BlockState s) {
        Info i = s.antimatter$mesh;
        return i != null && i.table == this ? i : make(s);
    }

    int cell(BlockState s) {
        return info(s).cell;
    }

    /** A state by the game's number. */
    Info byGameId(int id) {
        Info[] known = byGameId;
        if (id < known.length && known[id] != null) return known[id];
        BlockState s = Block.BLOCK_STATE_REGISTRY.byId(id);
        if (s == null) throw new IllegalStateException("no block state " + id);
        Info i = info(s);
        synchronized (this) {
            known = byGameId;
            if (id >= known.length) known = Arrays.copyOf(known, Math.max(id + 1, Block.BLOCK_STATE_REGISTRY.size()));
            java.lang.invoke.VarHandle.releaseFence();
            known[id] = i;
            byGameId = known;
        }
        return i;
    }

    private synchronized Info make(BlockState s) {
        Info i = s.antimatter$mesh;
        if (i != null && i.table == this) return i;
        i = known.get(s);
        if (i != null) return s.antimatter$mesh = i;
        i = new Info(this, s);
        fill(i, s);
        if (count == infos.length) infos = Arrays.copyOf(infos, count * 2);
        if (count > 0xFFFF) throw new IllegalStateException("more than 65535 block states");
        i.cell |= count;
        infos[count++] = i;
        infos = infos; // published before the state names it
        known.put(s, i);
        java.lang.invoke.VarHandle.releaseFence();
        s.antimatter$mesh = i;
        return i;
    }

    private void fill(Info i, BlockState s) {
        Block block = s.getBlock();
        boolean air = s.isAir(), dynamic = block.hasDynamicShape();
        i.blockEntity = !air && s.hasBlockEntity();
        i.number = Block.BLOCK_STATE_REGISTRY.getId(s) & 0xFFFFFF;
        i.emission = s.getLightEmission();
        i.emissive = s.emissiveRendering();
        i.asks = !ee.vance.antimatter.neo.Models.plain(s);
        i.glows = i.emissive || i.emission > 0 || i.asks;
        i.offset = s.hasOffsetFunction();
        i.solidMaterial = s.isSolid();
        i.fluidState = s.getFluidState();
        i.liquid = i.fluidState.getType();
        i.fluid = !air && !i.fluidState.isEmpty();
        if (i.fluid) i.fluidNumber = Block.BLOCK_STATE_REGISTRY.getId(i.fluidState.createLegacyBlock()) & 0xFFFFFF;
        i.fluidHeight = i.fluidState.getOwnHeight();
        i.left = i.fluid && !ee.vance.antimatter.neo.Models.plain(i.liquid, game.fluidModelSet);
        i.overlay = Seam.fluidOverlay(block, block instanceof HalfTransparentBlock || block instanceof LeavesBlock);
        i.full = dynamic ? Info.PLACE : s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ? Info.YES : Info.NO;
        Rules rules = RULES.get(block.getClass());
        i.shadeAtPlace = rules.shade == BlockBehaviour.class ? dynamic : !own(rules.shade);
        i.shade = i.shadeAtPlace ? Float.NaN : s.getShadeBrightness(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        for (Direction d : Part.DIRS) {
            var shape = s.getFaceOcclusionShape(d);
            if (shape == Shapes.block()) i.fullSides |= 1 << d.ordinal();
            if (shape == Shapes.empty()) i.openSides |= 1 << d.ordinal();
        }
        i.skips = rules.skip != BlockBehaviour.class;
        if (!air && s.getRenderShape() == RenderShape.MODEL) model(i, s);

        i.slanted = i.model && switch (i.how) {
            case Info.ONE -> i.one.slanted;
            case Info.PICK -> Arrays.stream(i.pick).anyMatch(p -> p.slanted);
            case Info.MANY -> Arrays.stream(i.many).flatMap(Arrays::stream).anyMatch(p -> p.slanted);
            default -> true;
        };
        i.bare = i.fluid && !i.model && !i.blockEntity;
        int bits = 0;
        if (s.isLightPermeable()) bits |= Build.THIN;
        if (i.shade == 1.0F) bits |= Build.BRIGHT;
        else if (i.shade != 0.2F) bits |= Build.ODD;
        if (s.isSolidRender()) bits |= Build.SOLID;
        if (i.glows) bits |= Build.GLOW;
        if (i.blockEntity || i.fluid || i.model) bits |= Build.WORK;
        if (i.left) bits |= Build.WORK;
        else if (i.model && !i.blockEntity && !i.fluid && !i.foreign && hides(i)) bits |= Build.COVER;
        i.cell = bits;
    }

    /** All faces are of the kind that a full block in front hides. */
    private static boolean hides(Info i) {
        return switch (i.how) {
            case Info.ONE -> i.one.hidesAll;
            case Info.PICK -> all(i.pick);
            case Info.MANY -> Arrays.stream(i.many).allMatch(Table::all);
            default -> false;
        };
    }

    private static boolean odd(Info i) {
        return switch (i.how) {
            case Info.ONE -> i.one.odd;
            case Info.PICK -> Arrays.stream(i.pick).anyMatch(p -> p.odd);
            case Info.MANY -> Arrays.stream(i.many).flatMap(Arrays::stream).anyMatch(p -> p.odd);
            default -> false;
        };
    }

    private static boolean all(Part[] p) {
        for (Part x : p) if (!x.hidesAll) return false;
        return true;
    }

    private void model(Info i, BlockState s) {
        BlockStateModelSet models = game.blockModelSet;
        BlockStateModel m = models.get(s);
        boolean theirs = i.asks || !Seam.plainModel(m);
        i.solidLayer = ModelBlockRenderer.forceOpaque(game.cutoutLeaves, s);
        i.game = m;
        i.model = true;
        Part[] single;
        if (m.getClass() == SingleVariant.class) {
            if ((single = variants(m, i.solidLayer)) != null) {
                i.how = Info.ONE;
                i.one = single[0];
                if (i.one.empty) i.model = false;
            }
        } else if (m.getClass() == WeightedVariants.class) {
            if ((single = variants(m, i.solidLayer)) != null) {
                i.how = Info.PICK;
                i.pick = single;
            }
        } else if (m.getClass() == MultiPartModel.class) {
            List<BlockStateModel> list = ((MultiPartModel) m).shared.selectModels(s);
            Part[][] many = new Part[list.size()][];
            boolean ok = true;
            for (int k = 0; k < many.length && ok; k++) ok = (many[k] = variants(list.get(k), i.solidLayer)) != null;
            if (ok) {
                i.how = Info.MANY;
                i.many = many;
                if (many.length == 0) i.model = false;
            }
        }
        if (theirs || odd(i)) {
            i.how = Info.ASK;
            i.foreign = i.model = true;
        }
        if (i.how == Info.NONE) {
            i.how = Info.ASK;
            i.foreign = !askable(m);
        }
        if (i.how == Info.ONE && !i.left) i.leaf = leaf(i, LeafCulling.of(s, m));
        List<net.minecraft.client.color.block.BlockTintSource> sources = game.blockColors.getTintSources(s);
        i.tints = new Tints.Source[sources.size()];
        for (int k = 0; k < i.tints.length; k++) i.tints[k] = Tints.source(sources.get(k), s);
    }

    /** The sides of a leaf with filled gaps, four ways; its own sides where the atlas has no such texture. */
    private Part[] leaf(Info i, LeafCulling.Leaf leaf) {
        if (leaf == null) return null;
        Part[] out = new Part[LeafCulling.VARIANTS];
        for (int k = 0; k < out.length; k++) {
            List<BakedQuad> filled = leaf.filled(k);
            out[k] = i.one;
            if (filled == null) continue;
            List<List<BakedQuad>> sides = new ArrayList<>(7);
            for (BakedQuad q : filled) sides.add(List.of(q));
            sides.add(List.of());
            Part p = Part.of(this, sides, i.one.smooth, i.solidLayer);
            if (p != null) out[k] = p;
        }
        return out;
    }

    /** The parts to choose from, one entry per unit of weight; null when this is not one of the game's two simple kinds. */
    private Part[] variants(BlockStateModel m, boolean solid) {
        if (m.getClass() == SingleVariant.class) {
            Part p = part(((SingleVariant) m).model, solid);
            return p == null ? null : new Part[]{p};
        }
        if (m.getClass() != WeightedVariants.class) return null;
        var entries = ((WeightedVariants) m).list.unwrap();
        int total = 0;
        for (var e : entries) total += e.weight();
        if (total <= 0 || total > 4096) return null;
        // one entry alone still draws a number from the game's random source, but nothing after it depends on that
        Part[] out = new Part[total];
        int at = 0;
        for (var e : entries) {
            if (e.value().getClass() != SingleVariant.class) return null;
            Part p = part(((SingleVariant) e.value()).model, solid);
            if (p == null) return null;
            Arrays.fill(out, at, at += e.weight(), p);
        }
        return out;
    }

    /** A model of another kind may still be made of the game's own parts, which it picks by chance and not by place. */
    private static boolean askable(BlockStateModel m) {
        List<BlockStateModelPart> out = new ArrayList<>();
        m.collectParts(RandomSource.createThreadLocalInstance(42L), out);
        for (BlockStateModelPart p : out) if (p.getClass() != SimpleModelWrapper.class) return false;
        return own(m.getClass());
    }

    /** The numbers of a part; null when it is not the game's own kind of part or does not fit. */
    synchronized Part part(BlockStateModelPart part, boolean solid) {
        if (part.getClass() != SimpleModelWrapper.class) return null;
        return (solid ? solidParts : parts).computeIfAbsent(part, p -> Part.of(this, p, solid));
    }

    synchronized FluidLook fluid(net.minecraft.world.level.material.FluidState f) {
        return fluids.computeIfAbsent(f.getType(), t -> {
            FluidModel m = game.fluidModelSet.get(f);
            return new FluidLook(m, m.tintSource() == null ? null : Tints.source(m.tintSource(), f.createLegacyBlock()));
        });
    }

    /** The number of a quad: equal quads (the game compares their content) share one, in whatever layer they are drawn. */
    synchronized int quad(BakedQuad q) {
        Integer known = quads.get(q);
        if (known != null) return known;
        int id = quadCount;
        if (id == address.length * BLOCK) {
            ByteBuffer b = ByteBuffer.allocateDirect(BLOCK * Records.SIZE);
            ByteBuffer[] m = Arrays.copyOf(memory, memory.length + 1);
            long[] a = Arrays.copyOf(address, m.length);
            m[m.length - 1] = b;
            a[m.length - 1] = MemoryUtil.memAddress(b);
            memory = m;
            address = a;
        }
        long at = record(id);
        for (int i = 0; i < 4; i++) {
            Vector3fc v = q.position(i);
            Records.corner(at, i, v.x(), v.y(), v.z(), q.packedUV(i));
            MemoryUtil.memPutInt(at + i * 32L + 20, net.minecraft.util.ARGB.toABGR(q.bakedColors().color(i)));
        }
        Records.finish(at, q.direction().ordinal());
        if (Records.FREE) Records.pack(at); // always: a pack may be chosen later, and nobody else reads these bytes
        quadCount = id + 1;
        quads.put(q, id);
        return id;
    }

    long record(int id) {
        return address[id / BLOCK] + (long) (id % BLOCK) * Records.SIZE;
    }

    int states() {
        return count - 1;
    }

    /** Whose versions of two methods the blocks of a class use. */
    private record Rules(Class<?> shade, Class<?> skip) {
    }

    private static final ClassValue<Rules> RULES = new ClassValue<>() {
        @Override
        protected Rules computeValue(Class<?> c) {
            return new Rules(owner(c, "getShadeBrightness"), owner(c, "skipRendering"));
        }
    };

    /** The class whose version of a method a block uses. */
    private static Class<?> owner(Class<?> c, String method) {
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (var m : k.getDeclaredMethods()) if (m.getName().equals(method) && !m.isBridge()) return k;
        }
        return BlockBehaviour.class;
    }

    static boolean own(Class<?> c) {
        return c.getName().startsWith("net.minecraft.");
    }
}
