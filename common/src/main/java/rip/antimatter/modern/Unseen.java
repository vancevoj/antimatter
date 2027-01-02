package rip.antimatter.modern;

import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

/**
 * Entities and block entities nobody can see are neither read nor drawn ({@code render.entityCull}). The game draws
 * everything whose section was ever built, also in caves below and behind walls. Hidden is only what is proven hidden
 * in this very frame, in one of two ways:
 * <ul>
 * <li>None of the sections its box touches was reached by the game's own walk through open sections, from which the land
 * is drawn: there is no land around it either.</li>
 * <li>A layer of full blocks closes every sight line to its box ({@link Wall}). The blocks are the ones of the meshes on
 * the screen ({@link Solid}), not of the world, so nothing is hidden behind a wall that is already gone.</li>
 * </ul>
 * All block entities of a section are tried together first. What was not hidden is tried again a few frames later: that
 * only means it is drawn a little longer. Asked by every core that reads entities.
 */
public final class Unseen {
    /** Largest wall looked at for one thing and for all block entities of a section. */
    private static final int ONE = 48, ALL = 256;
    private static final LongAdder asked = new LongAdder(), unreached = new LongAdder(), walled = new LongAdder(), tags = new LongAdder(), blocksAsked = new LongAdder(), blocksOut = new LongAdder(), blocksWalled = new LongAdder(), groups = new LongAdder(), proofs = new LongAdder();

    // ---- this frame (written by the game thread before the other cores begin)
    private static boolean on, walls;
    private static double ex, ey, ez, sway;
    private static ViewArea grid;
    private static SectionOcclusionGraph.Node[] reached;
    private static Frustum frustum;
    private static int pass;
    private static long frames;
    /** The walk the list of sections in view was last filled from. */
    private static SectionOcclusionGraph.GraphState filledFrom;

    private Unseen() {
    }

    /** The world is left. */
    public static void forget() {
        on = walls = false;
        grid = null;
        reached = null;
        frustum = null;
        filledFrom = null;
    }

    public static void filled(SectionOcclusionGraph.GraphState state) {
        filledFrom = state;
    }

    /** Before the first entity of a frame. */
    public static void frame(Camera c, LevelRenderer renderer, Frustum view) {
        on = walls = false;
        pass++;
        Minecraft mc = Minecraft.getInstance();
        ViewArea area = renderer.viewArea;
        SectionOcclusionGraph.GraphState g = filledFrom;
        if (!Feature.ENTITY_CULL.on() && !Feature.TERRAIN_OCCLUSION.on() || ShaderBridge.packActive() /* its shadows show what the eye does not see */ || g == null || area == null || !mc.smartCull || mc.wireframe /* land drawn as lines hides nothing */ || renderer.capturedFrustum != null || mc.gameRenderer.isPanoramicMode() || renderer.visibleSections.isEmpty()) return;
        if (mc.player == null || mc.player.isSpectator() && mc.level.getBlockState(c.blockPosition()).isSolidRender()) return; // from inside a block the game looks through everything
        grid = area;
        reached = g.storage().sectionToNodeMap.nodes;
        if (reached.length != area.sections.length) return;
        ex = c.position().x;
        ey = c.position().y;
        ez = c.position().z;
        sway = mc.options.bobView().get() && mc.getCameraEntity() instanceof AbstractClientPlayer p ? Math.abs(p.avatarState().getInterpolatedBob(c.getPartialTickTime())) + 1.0E-3 : 0;
        frustum = view;
        // Reached by the walk is not enough: a section may wait there for its neighbours or for the next frame, and then it is not drawn.
        var listed = renderer.visibleSections;
        for (int i = 0, n = listed.size(); i < n; i++) listed.get(i).antimatter$listed = pass;
        frames++;
        if (EYES.get().now().close()) return;
        walls = true;
        on = Feature.ENTITY_CULL.on();
    }

    /** Whether the blocks of the meshes on the screen can be asked for walls in this frame, by {@link HiddenLand} too. */
    static boolean walls() {
        return walls;
    }

    /** Whether {@link #prove} looks for a wall again, or still waits after the last time there was none. */
    static boolean due(long memory) {
        int next = (int) (memory >>> 32);
        return next == 0 || next - pass <= 0;
    }

    // ---------------------------------------------------------------- the blocks on the screen

    /** One per core. */
    private static final class Eyes implements Wall.Blocks {
        final Wall wall = new Wall(this);
        private final long[] keys = new long[64];
        private final long[][] bits = new long[64][];
        private int of = -1;

        /**
         * A full block right at the eye. The camera cuts away what is closer than its near plane, up to this far in the corners of a wide view. One looks into the block then, and there is nothing:
         * blocks beside each other have no faces between them. So a wall that begins there hides nothing at all.
         */
        boolean close() {
            double r = 0.23 + sway;
            for (int x = Wall.floor(ex - r); x <= Wall.floor(ex + r); x++) for (int y = Wall.floor(ey - r); y <= Wall.floor(ey + r); y++) for (int z = Wall.floor(ez - r); z <= Wall.floor(ez + r); z++) if (solid(x, y, z)) return true;
            return false;
        }

        /** In this frame's list, or outside of the picture, where it does not matter. */
        private static boolean drawn(RenderSection s, int sx, int sy, int sz) {
            return s.antimatter$listed == pass || reached[s.index] != null && !frustum.isVisible(new AABB(sx << 4, sy << 4, sz << 4, (sx << 4) + 16, (sy << 4) + 16, (sz << 4) + 16));
        }

        /** The full blocks of a section as its mesh shows them, or null: none, or it is not drawn. */
        private long[] section(int sx, int sy, int sz) {
            int i = sx * 31 + sy * 7 + sz & 63;
            long key = (long) (sx & 0x3FFFFF) << 42 | (long) (sz & 0x3FFFFF) << 20 | sy & 0xFFFFF;
            if (keys[i] != key) {
                keys[i] = key;
                RenderSection s = grid.getRenderSection(SectionPos.asLong(sx, sy, sz));
                bits[i] = s != null && s.getSectionNode() == SectionPos.asLong(sx, sy, sz) && drawn(s, sx, sy, sz) && s.getSectionMesh() instanceof CompiledSectionMesh m ? m.antimatter$solid : null;
            }
            return bits[i];
        }

        @Override
        public boolean solid(int x, int y, int z) {
            return Solid.has(section(x >> 4, y >> 4, z >> 4), x, y, z);
        }

        @Override
        public boolean filled(int a, int i, int u0, int u1, int v0, int v1) {
            for (int su = u0 >> 4; su <= u1 >> 4; su++) {
                int p0 = Math.max(u0, su << 4) & 15, p1 = Math.min(u1, (su << 4) + 15) & 15;
                for (int sv = v0 >> 4; sv <= v1 >> 4; sv++) {
                    long[] b = a == 0 ? section(i >> 4, su, sv) : a == 1 ? section(sv, i >> 4, su) : section(su, sv, i >> 4);
                    if (b == null) return false;
                    if (b != Solid.FULL && !Solid.filled(b, a, i & 15, p0, p1, Math.max(v0, sv << 4) & 15, Math.min(v1, (sv << 4) + 15) & 15)) return false;
                }
            }
            return true;
        }

        Eyes now() {
            if (of != pass) {
                of = pass;
                Arrays.fill(keys, Long.MIN_VALUE);
            }
            return this;
        }
    }

    private static final ThreadLocal<Eyes> EYES = ThreadLocal.withInitial(Eyes::new);

    /**
     * Tries to prove the box hidden. {@code memory} is what is remembered about the thing: the frame of the next try, how
     * often it failed in a row, and the wall that hid it last. Returns the new memory; the thing is hidden when the
     * lowest bit is set.
     */
    static long prove(long memory, int spread, double x0, double y0, double z0, double x1, double y1, double z1, int most) {
        int next = (int) (memory >>> 32);
        if (next != 0 && next - pass > 0) return memory & ~1L;
        int fails = (int) (memory >>> 1 & 15), axis = (int) (memory >>> 5 & 7), layer = (int) memory >> 8;
        Eyes e = EYES.get().now();
        if (e.wall.hides(ex, ey, ez, sway, x0, y0, z0, x1, y1, z1, most, axis, layer)) {
            proofs.increment();
            return (long) (e.wall.wonLayer << 8 | e.wall.wonAxis << 5 | 1) & 0xFFFFFFFFL;
        }
        // after 4, 8, 16, 32, 64 frames, not all in the same one
        int f = Math.min(fails, 4), at = pass + (4 << f) - (spread & Math.max(3, (1 << f) - 1));
        return (long) (at == 0 ? 1 : at) << 32 | Math.min(fails + 1, 15) << 1;
    }

    /** No section the box touches was reached by the walk. */
    private static boolean unreached(double x0, double y0, double z0, double x1, double y1, double z1) {
        int ax = Wall.floor(x0) >> 4, ay = Wall.floor(y0) >> 4, az = Wall.floor(z0) >> 4, bx = Wall.floor(x1) >> 4, by = Wall.floor(y1) >> 4, bz = Wall.floor(z1) >> 4;
        for (int x = ax; x <= bx; x++) for (int y = ay; y <= by; y++) for (int z = az; z <= bz; z++) {
            RenderSection s = grid.getRenderSection(SectionPos.asLong(x, y, z));
            if (s == null || s.getSectionNode() != SectionPos.asLong(x, y, z) || reached[s.index] != null) return false; // outside the grid: the game decides
        }
        return true;
    }

    // ---------------------------------------------------------------- entities

    /** What is left to draw of an entity. */
    public static final int EVERYTHING = 0, NOTHING = 1, TAG = 2;

    /** The game would draw this entity: is it certain that nobody can see it? Then nothing is left, or its name and leash, which show through walls or reach further. */
    public static int left(Entity e, EntityRenderDispatcher renderers) {
        if (!on) return EVERYTHING;
        try {
            asked.increment();
            int next = (int) (e.antimatter$unseen >>> 32);
            if (next != 0 && next - pass > 0) return EVERYTHING; // seen a moment ago
            @SuppressWarnings("unchecked")
            EntityRenderer<Entity, ?> r = (EntityRenderer<Entity, ?>) renderers.getRenderer(e);
            if (r == null || !PLAIN.get(r.getClass()) || !r.affectedByCulling(e)) return EVERYTHING;
            AABB b = r.getBoundingBoxForCulling(e);
            double w = b.maxX - b.minX, h = b.maxY - b.minY;
            if (!(w > 0 && w <= 4 && h > 0 && h <= 6)) return EVERYTHING; // also not a number; and without a size (marker armour stands) the box says nothing about the model
            Reach reach = Reach.of(e.getType());
            if (reach == null) return EVERYTHING;
            double more = Math.max(1, w / reach.width), out = Math.max(reach.side * more, r.shadowRadius - w / 2), up = reach.up * more, down = Math.max(reach.down * more, r.shadowRadius);
            if (e instanceof LivingEntity l) {
                if (UNUSUAL.contains(l.getPose())) return EVERYTHING;
                ItemStack one = l.getMainHandItem(), two = l.getOffhandItem();
                if (!one.isEmpty() || !two.isEmpty()) {
                    double held = one.has(DataComponents.KINETIC_WEAPON) || two.has(DataComponents.KINETIC_WEAPON) || one.is(Items.TRIDENT) || two.is(Items.TRIDENT) ? 2 : 1;
                    out += held;
                    up += held;
                    down += held * 0.6;
                }
                if (!l.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) { // a banner, a block, a head
                    out += 0.5;
                    up += 1.5;
                }
                if (l.getItemBySlot(EquipmentSlot.CHEST).has(DataComponents.GLIDER)) out += 1;
            }
            if (e.hasCustomName()) up = down = Math.max(up, down) + 0.1; // some names turn a mob upside down
            double x0 = b.minX - out, y0 = b.minY - down, z0 = b.minZ - out, x1 = b.maxX + out, y1 = b.maxY + up, z1 = b.maxZ + out;
            boolean away = unreached(x0, y0, z0, x1, y1, z1);
            if (!away && ((e.antimatter$unseen = prove(e.antimatter$unseen, e.getId(), x0, y0, z0, x1, y1, z1, ONE)) & 1) == 0) return EVERYTHING;
            int left = shows(e, renderers);
            if (left == EVERYTHING) e.antimatter$unseen = (long) (pass + 32 | 1) << 32;
            else (left == TAG ? tags : away ? unreached : walled).increment();
            return left;
        } catch (Throwable t) {
            Guard.fail(Feature.ENTITY_CULL, t);
            return EVERYTHING;
        }
    }

    /**
     * How far the model of a kind of entity reaches out of the box it is culled by: sideways, up and down, for a box of this width, with a tenth of a
     * block and an eighth to spare. Measured over every animation, order of the server, swinging arm and turn of the head, as a baby, as a grown one and
     * angry; the last lines, things without a model of their own, are worked out by hand. Kinds that are not in here,
     * those of other mods too, are always drawn.
     */
    private record Reach(double width, double side, double up, double down) {
        private static final Map<EntityType<?>, Reach> ALL = new IdentityHashMap<>();

        static {
            for (String line : """
                1.38 0.9 0.5 0.3 acacia_boat bamboo_raft birch_boat cherry_boat dark_oak_boat jungle_boat mangrove_boat oak_boat pale_oak_boat poplar_boat spruce_boat
                1.38 0.9 0.6 0.3 acacia_chest_boat birch_chest_boat cherry_chest_boat dark_oak_chest_boat jungle_chest_boat mangrove_chest_boat oak_chest_boat pale_oak_chest_boat poplar_chest_boat spruce_chest_boat
                0.35 0.7 0.3 0.3 allay
                0.7 0.6 0.7 0.3 armadillo
                0.5 0.6 2.3 0.3 armor_stand
                0.5 0.6 0.3 0.7 arrow spectral_arrow
                0.75 1 0.6 0.3 axolotl
                1.38 0.9 0.9 0.3 bamboo_chest_raft
                0.5 0.6 0.3 0.3 bat cod
                0.55 0.7 0.7 0.4 bee
                0.6 0.6 0.3 0.3 blaze
                0.6 0.8 0.5 0.3 bogged enderman
                0.6 0.8 0.3 0.3 breeze pillager stray vindicator zombie
                0.31 0.4 0.3 0.3 breeze_wind_charge wind_charge
                1.7 2.1 2.7 1 camel camel_husk
                0.6 1.2 0.4 0.4 cat
                0.7 0.7 0.4 0.3 cave_spider
                0.98 0.6 0.3 0.4 chest_minecart command_block_minecart furnace_minecart spawner_minecart tnt_minecart
                0.4 0.6 0.4 0.3 chicken
                0.49 1.1 0.8 0.3 copper_golem
                0.9 0.8 0.6 0.3 cow mooshroom
                0.9 1.4 0.4 0.3 creaking
                0.6 1.1 0.5 0.4 creeper
                1 0.3 0.3 0.3 cushion
                0.9 1.2 0.6 0.9 dolphin
                1.4 1.2 1.5 0.3 donkey
                0.6 0.9 0.3 0.3 drowned frostbite piglin zombified_piglin
                2 5.3 2.9 1.8 elder_guardian
                2 0.3 0.4 1.3 end_crystal
                0.4 0.3 0.3 0.3 endermite
                0.6 0.7 0.3 0.3 evoker parched piglin_brute skeleton villager
                0.5 0.8 0.8 1.1 evoker_fangs
                0.6 1.3 0.7 0.5 fox
                0.5 0.9 0.4 0.3 frog
                4 2.5 0.3 4.4 ghast
                0.8 0.7 0.3 1.6 glow_squid
                0.9 1 1.2 0.3 goat
                0.85 2.4 1.3 0.8 guardian
                4 1.1 0.3 0.3 happy_ghast
                1.4 1.6 1 0.3 hoglin zoglin
                0.98 0.6 0.4 0.4 hopper_minecart minecart
                1.4 1.4 1.6 0.3 horse
                0.6 0.9 0.5 0.3 husk
                1.4 1.5 1.3 0.3 iron_golem
                0.38 0.3 0.3 0.6 leash_knot
                0.9 1.2 0.7 0.3 llama trader_llama
                0.25 0.4 0.4 0.3 llama_spit
                0.52 0.3 0.3 0.3 magma_cube slime
                1.4 1.2 1.4 0.3 mule
                0.88 1.3 0.4 0.5 nautilus zombie_nautilus
                0.6 1.5 0.4 0.3 ocelot
                1.3 1.7 1.7 1 panda
                0.5 0.3 0.3 0.3 parrot
                0.9 1.3 0.6 0.7 phantom
                0.9 0.8 0.5 0.3 pig
                1.4 1.3 0.9 0.3 polar_bear
                0.35 0.3 0.3 0.3 pufferfish
                0.49 0.8 0.9 0.4 rabbit
                1.95 2.5 0.8 0.3 ravager
                0.7 0.8 0.3 0.4 salmon
                0.9 0.8 0.4 0.3 sheep
                2 1.4 0.4 0.4 shulker
                0.31 0.3 0.3 0.3 shulker_bullet
                0.4 0.8 0.4 0.3 silverfish
                1.4 1.2 1.3 0.3 skeleton_horse zombie_horse
                3.1 1.5 0.5 0.8 sniffer
                0.7 0.5 0.3 0.3 snow_golem
                1.4 0.7 0.3 0.3 spider
                0.8 1.8 1.1 1.6 squid
                0.9 1.1 0.5 0.3 strider
                0.49 0.4 0.3 0.3 sulfur_cube
                0.4 0.4 0.3 0.3 tadpole
                3.5 0.3 0.3 0.3 trident
                0.5 0.5 0.3 0.3 tropical_fish
                1.2 1 0.4 0.3 turtle
                0.4 0.6 0.3 0.3 vex
                0.6 0.8 1.4 0.3 wandering_trader
                0.9 3.4 1.5 1.6 warden
                0.6 1.3 0.9 0.3 witch
                0.9 1.8 0.4 0.3 wither
                0.7 0.8 0.3 0.3 wither_skeleton
                0.31 0.6 0.4 0.3 wither_skull
                0.6 1 0.5 0.4 wolf
                0.6 0.8 0.4 0.3 zombie_villager
                0.25 0.8 1 0.5 item
                0.98 0.6 0.5 0.5 falling_block tnt
                0.75 0.6 0.5 0.5 item_frame glow_item_frame
                4 0.5 0.5 0.5 painting
                0.5 0.6 0.5 0.5 experience_orb
                0.25 0.9 0.9 0.7 snowball egg ender_pearl experience_bottle splash_potion lingering_potion eye_of_ender ice_ball firework_rocket small_fireball
                1 1.6 2 1.6 fireball dragon_fireball
                0.6 1.4 0.7 0.5 player mannequin
                """.split("\n")) {
                String[] p = line.strip().split(" ");
                Reach r = new Reach(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]));
                for (int i = 4; i < p.length; i++) BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.withDefaultNamespace(p[i])).ifPresent(t -> ALL.put(t, r));
            }
        }

        static Reach of(EntityType<?> type) {
            return ALL.get(type);
        }
    }

    /** Poses in which the body leaves its box: these are always drawn. */
    private static final Set<Pose> UNUSUAL = EnumSet.of(Pose.SLEEPING, Pose.SWIMMING, Pose.FALL_FLYING, Pose.SPIN_ATTACK, Pose.DYING, Pose.EMERGING, Pose.DIGGING);

    /** What shows of an entity whose box cannot be seen. */
    private static int shows(Entity e, EntityRenderDispatcher renderers) {
        Minecraft mc = Minecraft.getInstance();
        if (e instanceof FishingHook || e instanceof Display || e == renderers.crosshairPickEntity || e.displayFireAnimation() || e.isVehicle() && e.hasIndirectPassenger(mc.player) || mc.shouldEntityAppearGlowing(e)) return EVERYTHING;
        if (e instanceof LivingEntity l && l.deathTime > 0) return EVERYTHING;
        return (e instanceof Player || e.shouldShowName()) && e.distanceToSqr(ex, ey, ez) < 65 * 65 || e instanceof Leashable l && l.getLeashHolder() != null ? TAG : NOTHING;
    }

    /** Renderers that leave the game's own question alone, whether an entity is in the picture: the others draw beams and the like. */
    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getName().startsWith("net.minecraft.") && type.getMethod("shouldRender", Entity.class, Frustum.class, double.class, double.class, double.class).getDeclaringClass() == EntityRenderer.class;
            } catch (Throwable t) {
                return false;
            }
        }
    };

    // ---------------------------------------------------------------- block entities

    /** Renderers that draw up to one and up to two blocks outside their own. Whole names, because a loader's game may have others. */
    private static final Set<String> NEAR = Set.of("net.minecraft.client.renderer.blockentity.SignRenderer", "net.minecraft.client.renderer.blockentity.HangingSignRenderer", "net.minecraft.client.renderer.blockentity.ChestRenderer",
            "net.minecraft.client.renderer.blockentity.EnchantTableRenderer", "net.minecraft.client.renderer.blockentity.LecternRenderer",
            "net.minecraft.client.renderer.blockentity.TheEndPortalRenderer", "net.minecraft.client.renderer.blockentity.SkullBlockRenderer",
            "net.minecraft.client.renderer.blockentity.ShulkerBoxRenderer", "net.minecraft.client.renderer.blockentity.BellRenderer", "net.minecraft.client.renderer.blockentity.CampfireRenderer",
            "net.minecraft.client.renderer.blockentity.BrushableBlockRenderer", "net.minecraft.client.renderer.blockentity.DecoratedPotRenderer",
            "net.minecraft.client.renderer.blockentity.VaultRenderer", "net.minecraft.client.renderer.blockentity.ShelfRenderer"),
            FARTHER = Set.of("net.minecraft.client.renderer.blockentity.BannerRenderer", "net.minecraft.client.renderer.blockentity.ConduitRenderer", "net.minecraft.client.renderer.blockentity.SpawnerRenderer",
            "net.minecraft.client.renderer.blockentity.TrialSpawnerRenderer", "net.minecraft.client.renderer.blockentity.CopperGolemStatueBlockRenderer");

    /** How far a renderer draws outside its block, or -1: not known, or far. */
    private static final ClassValue<Integer> REACH = new ClassValue<>() {
        @Override
        protected Integer computeValue(Class<?> type) {
            String n = type.getName();
            if (!NEAR.contains(n) && !FARTHER.contains(n)) return -1;
            try {
                if (type.getMethod("getViewDistance").getDeclaringClass() != BlockEntityRenderer.class || type.getMethod("shouldRender", BlockEntity.class, Vec3.class).getDeclaringClass() != BlockEntityRenderer.class
                        || type.getMethod("shouldRenderOffScreen").getDeclaringClass() != BlockEntityRenderer.class) return -1;
            } catch (Throwable t) {
                return -1;
            }
            return NEAR.contains(n) ? 1 : FARTHER.contains(n) ? 2 : -1;
        }
    };

    /** The block entities of one section: those that can be tried together, and the box around them. */
    public static final class Group {
        final List<BlockEntity> rest = new ArrayList<>();
        double x0 = 1e30, y0 = 1e30, z0 = 1e30, x1 = -1e30, y1 = -1e30, z1 = -1e30;
        int count;
        long memory;

        Group(List<BlockEntity> all, BlockEntityRenderDispatcher renderers) {
            for (BlockEntity e : all) {
                BlockEntityRenderer<?, ?> r = renderers.getRenderer(e);
                int out = r == null ? 0 : REACH.get(r.getClass());
                if (out < 0) {
                    rest.add(e);
                    continue;
                }
                BlockPos p = e.getBlockPos();
                x0 = Math.min(x0, p.getX() - out);
                y0 = Math.min(y0, p.getY() - out);
                z0 = Math.min(z0, p.getZ() - out);
                x1 = Math.max(x1, p.getX() + 1 + out);
                y1 = Math.max(y1, p.getY() + 1 + out);
                z1 = Math.max(z1, p.getZ() + 1 + out);
                count++;
            }
        }
    }

    /** What is left to draw of a section's block entities. Game thread. */
    public static List<BlockEntity> left(RenderSection section, List<BlockEntity> all, BlockEntityRenderDispatcher renderers) {
        if (!on || all.isEmpty() || !(section.getSectionMesh() instanceof CompiledSectionMesh mesh) || mesh.getRenderableBlockEntities() != all) return all;
        try {
            Group g = mesh.antimatter$group;
            if (g == null) mesh.antimatter$group = g = new Group(all, renderers);
            if (g.count == 0) return all;
            blocksAsked.add(g.count);
            double dx = Math.max(0, Math.max(g.x0 - ex, ex - g.x1)), dy = Math.max(0, Math.max(g.y0 - ey, ey - g.y1)), dz = Math.max(0, Math.max(g.z0 - ez, ez - g.z1));
            if (dx * dx + dy * dy + dz * dz > 64 * 64 || !frustum.isVisible(new AABB(g.x0, g.y0, g.z0, g.x1, g.y1, g.z1))) {
                blocksOut.add(g.count);
                return g.rest;
            }
            g.memory = prove(g.memory, section.index, g.x0, g.y0, g.z0, g.x1, g.y1, g.z1, ALL);
            if ((g.memory & 1) == 0) return all;
            groups.increment();
            blocksWalled.add(g.count);
            return g.rest;
        } catch (Throwable t) {
            Guard.fail(Feature.ENTITY_CULL, t);
            return all;
        }
    }

    /** The game would draw this block entity: is it outside the picture, or is it certain that nobody can see it? */
    public static boolean hides(BlockEntity e, BlockEntityRenderer<?, ?> r) {
        if (!on) return false;
        try {
            int out = REACH.get(r.getClass());
            if (out < 0) return false;
            BlockPos p = e.getBlockPos();
            double x0 = p.getX() - out, y0 = p.getY() - out, z0 = p.getZ() - out, x1 = p.getX() + 1 + out, y1 = p.getY() + 1 + out, z1 = p.getZ() + 1 + out;
            if (!frustum.isVisible(new AABB(x0, y0, z0, x1, y1, z1))) {
                blocksOut.increment();
                return true;
            }
            long m = e.antimatter$unseen = prove(e.antimatter$unseen, p.getX() + p.getZ(), x0, y0, z0, x1, y1, z1, ONE);
            if ((m & 1) == 0) return false;
            blocksWalled.increment();
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.ENTITY_CULL, t);
            return false;
        }
    }

    private static long f3Frames, f3Asked, f3Hidden;
    private static String f3 = "0 hidden";

    /** For F3: how many mobs and other entities are left out because nobody can see them, on average since it was asked last. */
    public static String f3() {
        long n = frames - f3Frames, all = asked.sum(), out = unreached.sum() + walled.sum();
        if (n > 0) {
            f3 = rip.antimatter.client.F3Facts.part(Math.round((double) (out - f3Hidden) / n), Math.round((double) (all - f3Asked) / n), "hidden");
            f3Frames = frames;
            f3Asked = all;
            f3Hidden = out;
        }
        return f3;
    }

    public static String stats() {
        double f = Math.max(1, frames);
        return String.format(Locale.ROOT, "Unseen: %s, per frame %.1f entities asked, %.1f in land that is not drawn, %.1f behind walls, %.1f with only their name or leash; %.1f block entities, %.1f outside the picture, %.1f behind walls (%.1f whole sections); %.1f proofs",
                Feature.ENTITY_CULL.on() ? "on" : "off", asked.sum() / f, unreached.sum() / f, walled.sum() / f, tags.sum() / f, blocksAsked.sum() / f, blocksOut.sum() / f, blocksWalled.sum() / f, groups.sum() / f, proofs.sum() / f);
    }
}
