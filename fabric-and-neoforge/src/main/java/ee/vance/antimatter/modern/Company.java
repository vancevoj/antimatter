package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.core.Solo;
import ee.vance.antimatter.platform.Others;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The {@link Crowd} next to other mods. Code of other mods was written for the game thread, so none of it may run on
 * another core. What only consists of the game's own classes goes to the crowd, all the rest is drawn by the game as
 * always:
 * <ul>
 * <li>Before: renderers, layers and models are looked through for classes of other mods, and whoever listens to the
 * drawing of a kind keeps that kind ({@link #guest}, {@link Others#listener}).</li>
 * <li>While it runs: every patch of another mod in the game's classes begins with a question ({@link ee.vance.antimatter.platform.Door}).
 * On another core the answer is {@link HandBack}: nothing of the patch runs, and the game thread does that entity the
 * game's own way. The same goes for items, blocks and their models of other mods.</li>
 * </ul>
 * Kinds that keep coming back stay with the game from then on. The log says once what stays and why.
 */
public final class Company {
    /** Other mods are here (a loader's library alone does not count). */
    static final boolean GUESTS = !Solo.alone();

    /** Everything stays with the game. */
    static final boolean CLOSED = GUESTS;

    private Company() {
    }

    /** Not an error: this one is for the game thread. One object per core, without a stack. */
    static final class HandBack extends RuntimeException {
        String why = "";
        /** Only this time: something had to be made that is there the next time. */
        boolean once;

        HandBack() {
            super("back to the game thread", null, false, false);
        }

        HandBack because(String why) {
            this.why = why;
            once = false;
            return this;
        }

        HandBack once() {
            why = "made on the game thread";
            once = true;
            return this;
        }
    }

    private static boolean away() {
        return Thread.currentThread() instanceof Crowd.Crew;
    }

    private static final HandBack HERE = new HandBack();

    private static HandBack back(String why) {
        return (Thread.currentThread() instanceof Crowd.Crew c ? c.back : HERE).because(why);
    }

    /** What the exception of a worker means: null when it is a real one. */
    static HandBack handedBack(Throwable t) {
        for (int i = 0; t != null && i < 8; i++, t = t.getCause()) if (t instanceof HandBack h) return h;
        return null;
    }

    // ---------------------------------------------------------------- what the crowd goes around

    /** Why entities and why block entities stay with the game altogether (null: they need not). */
    static String entities, blocks;
    /** Another mod has a say in what is visible: the game thread asks before an entity goes to the crowd. */
    static boolean askFirst;
    private static boolean looked;

    static void look() {
        if (looked) return;
        looked = true;
        if (!GUESTS) return;
        String r = "net.minecraft.client.renderer.";
        String both = null;
        for (String c : new String[]{"SubmitNodeStorage", "SubmitNodeCollection"}) both = both != null ? both : Others.patches(r + c, false, "order", "submitShadow", "submitModel", "submitItem", "submitBlockModel");
        for (String c : new String[]{"ModelFeatureRenderer", "ItemFeatureRenderer", "BlockModelFeatureRenderer", "ShadowFeatureRenderer", "RenderTypeFeatureRenderer"})
            both = both != null ? both : Others.patches(r + "feature." + c, false, "prepareMainSubmit", "prepareOutlineSubmit", "prepareModel", "prepareGroup", "buildGroup", "getVertexBuilder", "executeGroup", "putPartQuads", "prepareSubmit");
        both = both != null ? both : Others.patches(r + "StagedVertexBuffer", false, "getVertexBuilder", "uploadDrawsToBuffers", "appendDraw", "endDraw", "upload");
        entities = both;
        blocks = both;
        String loop = Others.patches(r + "extract.LevelExtractor", true, "extractVisibleEntities");
        if (entities == null) entities = loop;
        for (String c : new String[]{"extract.LevelExtractor", "entity.EntityRenderDispatcher"}) if (entities == null) entities = Others.patches(r + c, false, "extractEntity", "submit");
        if (entities == null) entities = Others.patches(r + "LevelRenderer", true, "submitEntities");
        if (blocks == null) blocks = Others.patches(r + "extract.LevelExtractor", true, "extractVisibleBlockEntities");
        if (blocks == null) blocks = Others.patches(r + "blockentity.BlockEntityRenderDispatcher", false, "submit");
        if (blocks == null) blocks = Others.patches(r + "LevelRenderer", true, "submitBlockEntities");
        askFirst |= true;
        if (entities != null) Log.info("Crowd: entities stay with the game, " + entities + " changes how they are drawn");
        if (blocks != null) Log.info("Crowd: block entities stay with the game, " + blocks + " changes how they are drawn");
        if (askFirst && entities == null) Log.info("Crowd: another mod has a say in which entities are visible, so the game thread asks first");
    }

    // ---------------------------------------------------------------- renderers, layers, models

    /** Looked into: what draws. Of everything else only the class itself counts. */
    private static boolean inside(String c) {
        if (c.endsWith("RenderState") || c.startsWith("net.minecraft.client.renderer.entity.state.") || c.startsWith("net.minecraft.client.renderer.blockentity.state.")) return false;
        return c.startsWith("net.minecraft.client.model.") || c.startsWith("net.minecraft.client.renderer.entity.") || c.startsWith("net.minecraft.client.renderer.blockentity.") || c.startsWith("net.minecraft.client.renderer.item.")
                || c.startsWith("net.minecraft.client.renderer.special.") || c.startsWith("net.minecraft.client.renderer.block.model.") || c.startsWith("ee.vance.antimatter.");
    }

    private static final ClassValue<Field[]> FIELDS = new ClassValue<>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            List<Field> out = new ArrayList<>();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    Class<?> t = f.getType();
                    // A field of another mod's type was added by a patch, and only patches read it.
                    if (Modifier.isStatic(f.getModifiers()) || t.isPrimitive() || t == String.class || t.isEnum() || !known(t)) continue;
                    f.setAccessible(true);
                    out.add(f);
                }
            }
            return out.toArray(new Field[0]);
        }
    };

    private static final ClassValue<Boolean> KNOWN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> c) {
            while (c.isArray()) c = c.getComponentType();
            return c.isPrimitive() || Others.known(c.getName());
        }
    };

    static boolean known(Class<?> c) {
        return KNOWN.get(c);
    }

    /** The first class of another mod among what the object draws with (null: all of it is the game's own). */
    static String guest(Object root) {
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Object> open = new ArrayDeque<>();
        open.add(root);
        seen.add(root);
        try {
            for (Object o; (o = open.poll()) != null; ) {
                if (seen.size() > 50_000) return "something too large to look through";
                Class<?> c = o.getClass();
                if (!known(c)) return c.getName();
                if (o instanceof Collection<?> l) {
                    for (Object x : l) add(x, seen, open);
                } else if (o instanceof Map<?, ?> m) {
                    for (var x : m.entrySet()) {
                        add(x.getKey(), seen, open);
                        add(x.getValue(), seen, open);
                    }
                } else if (o instanceof Optional<?> x) {
                    add(x.orElse(null), seen, open);
                } else if (o instanceof Object[] a) {
                    for (Object x : a) add(x, seen, open);
                } else if (inside(c.getName()) && !(o instanceof EntityRenderDispatcher || o instanceof BlockEntityRenderDispatcher || o instanceof ItemModelResolver)) {
                    for (Field f : FIELDS.get(c)) add(f.get(o), seen, open);
                }
            }
            return null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "something unreadable (" + e + ")";
        }
    }

    private static void add(Object o, Set<Object> seen, ArrayDeque<Object> open) {
        // Models of blocks answer several cores at once anyway: sections are built like that.
        if (o != null && !(o instanceof BlockStateModel) && seen.add(o)) open.add(o);
    }

    /** Whether a renderer made anew is built like the game's: mods may have added or taken away layers. */
    static boolean same(Object a, Object b) {
        if (a.getClass() != b.getClass()) return false;
        if (!(a instanceof LivingEntityRenderer<?, ?, ?> x) || !(b instanceof LivingEntityRenderer<?, ?, ?> y)) return true;
        if (x.layers.size() != y.layers.size() || x.getModel().getClass() != y.getModel().getClass()) return false;
        for (int i = 0; i < x.layers.size(); i++) if (x.layers.get(i).getClass() != y.layers.get(i).getClass()) return false;
        return true;
    }

    // ---------------------------------------------------------------- one entity (any core, also the game thread with the crowd's renderers)

    /** Is there something about this entity that needs the game? */
    static void check(Entity e, Hand h) {
        if (e instanceof LivingEntity l) {
            for (EquipmentSlot s : EquipmentSlot.VALUES) {
                ItemStack i = l.getItemBySlot(s);
                if (!i.isEmpty() && Others.draws(i)) throw back("wears or holds " + i.getItem());
            }
        }
        if (e instanceof Leashable l) {
            Entity holder = l.getLeashHolder();
            if (holder != null && h.entities.getRenderer(holder) == null) throw back("on a lead of something the game draws");
        }
    }

    static void check(EntityRenderState s, Hand h) {
        if (Others.marked(s)) throw back("a mark of another mod");
    }

    // ---------------------------------------------------------------- items and blocks (called by patches in the game, any thread)

    /** Before the model of an item, or of a block somebody carries, is asked. Every core remembers which ones only consist of the game's own classes. */
    public static void model(Object m) {
        if (!GUESTS || !(Thread.currentThread() instanceof Crowd.Crew c)) return;
        Boolean k = c.models.get(m);
        if (k == null) c.models.put(m, k = guest(m) == null);
        if (!k) throw back("a model of another mod");
    }

    /** Before a block below an entity is asked for its shape. */
    public static void block(BlockState s) {
        if (GUESTS && away() && !SHAPE.get(s.getBlock().getClass())) throw back("a block of another mod");
    }

    /** The class leaves the questions about shapes to the game's own classes. */
    private static final ClassValue<Boolean> SHAPE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (known(type)) return true;
            for (String name : new String[]{"getShape", "getCollisionShape"}) {
                for (Class<?> c = type; c != null && c != BlockBehaviour.class; c = c.getSuperclass()) {
                    if (known(c)) break;
                    try {
                        c.getDeclaredMethod(name, BlockState.class, BlockGetter.class, BlockPos.class, CollisionContext.class);
                        return false;
                    } catch (NoSuchMethodException goOn) {
                        // asks its parent
                    }
                }
            }
            return true;
        }
    };

    /** A block of another mod with a block entity of the game (a chest in another wood) is asked by the renderer. */
    static boolean known(Block b) {
        return known(b.getClass());
    }

    // ---------------------------------------------------------------- the log

    private static final Map<String, Set<String>> SAID = new TreeMap<>();
    private static int others;
    private static boolean news;
    private static long newsAt;

    static synchronized void forget() {
        SAID.clear();
        others = 0;
        news = true;
        newsAt = System.nanoTime();
    }

    /** Whose code it is, as far as the name of a class tells. */
    static String owner(String c) {
        String[] p = c.split("\\.");
        return p.length < 3 || c.indexOf(' ') >= 0 ? c : String.join(".", List.of(p).subList(0, Math.min(3, p.length - 1)));
    }

    /** A kind of the game stays with it. Kinds of other mods are only counted. */
    static synchronized void stays(String id, String why) {
        news = true;
        newsAt = System.nanoTime();
        if (id.startsWith("minecraft:")) SAID.computeIfAbsent(why, k -> new TreeSet<>()).add(id.substring(10));
        else others++;
    }

    /** One line for everything that was found out, once nothing new came for a few seconds. */
    static synchronized void say(int kinds) {
        if (!news || !GUESTS || System.nanoTime() - newsAt < 5_000_000_000L) return;
        news = false;
        StringBuilder b = new StringBuilder("Crowd: several cores draw ").append(kinds).append(" kinds of entities and block entities.");
        if (!SAID.isEmpty()) b.append(" The game draws");
        int n = 0;
        for (var e : SAID.entrySet()) {
            if (++n > 8) {
                b.append(" and more for ").append(SAID.size() - 8).append(" other reasons");
                break;
            }
            b.append(n == 1 ? " " : ", ").append(e.getValue().stream().limit(5).reduce((x, y) -> x + " " + y).orElse(""));
            if (e.getValue().size() > 5) b.append(" and ").append(e.getValue().size() - 5).append(" more");
            b.append(" (").append(e.getKey()).append(')');
        }
        if (others > 0) b.append(SAID.isEmpty() ? " The game draws " : ", and ").append(others).append(" kinds of other mods");
        Log.info(b.toString());
    }
}
