package rip.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * Land behind land is not drawn. The graphics card itself decides, within the same frame: first it draws the sections
 * that could be seen in the frame before, then it looks at the depth of that picture and draws the ones that can be
 * seen now as well. A run of faces is left out only when the whole box around it lies behind every pixel it could
 * cover, so nothing visible is ever missing, whatever the camera does.
 */
public final class Occlusion {
    /** Asks the game's Vulkan code for a buffer that compute shaders may write (VulkanConstMixin). */
    public static final int STORAGE = 1 << 20;
    /** Below this many draws the look at the depth costs more than it can save. */
    private static final int FEW = 384;
    private static final int CELL = 4;
    static final int PUSH = 112;
    /** Where the shaders find the depth; the buffers take the other places from 0 to 7. */
    static final int DEPTH = 6;
    /** After so many frames of the same picture it is looked at twice more, so that nothing hidden is left in it. */
    private static final int CALM = 8;

    /** What the test needs of the graphics card, once per programming interface: {@link VulkanCard}, {@link GlCard}. */
    public interface Card {
        /** Makes everything but the programs. False: not possible here, and why() says so. */
        boolean setUp();

        String why();

        /** Makes the programs, a part of them with every call. True: all are there. On Vulkan another thread does it. */
        boolean make(String[] names, String[] sources);

        /** Commands follow, outside of any picture. */
        void begin();

        /** What the shaders see from here on: the buffers and the depth of the picture (null before it). */
        void bind(GpuBuffer[] all, GpuTextureView depth);

        /** What a shader wrote is copied to where the processor can read it, outside of any picture. Only where resting lists are used (Vulkan). */
        void read(GpuBuffer from, long at, GpuBuffer to, long bytes);

        /** Whether a draw can take the number of its commands from the graphics card's memory ({@link #clear}, {@link #counts}). */
        boolean counted();

        /** Sets a part of a buffer to zero, for the shaders that follow. Only where counted(). */
        void clear(GpuBuffer b, int from, int bytes);

        /** From now on draws from these places of a buffer read how many commands there are from that many whole numbers into another one. Null: no draw does. */
        void counts(GpuBuffer commands, Long2IntOpenHashMap places, GpuBuffer numbers);

        void run(int program, ByteBuffer settings, int x, int y);

        /** What was written is ready for the next shader. */
        void next();

        /** What was written is ready to be drawn from. */
        void drawable();

        /** The picture that is being drawn. */
        RenderPassDescriptor pass();

        /** Gets ready to go on with this picture later: what can go wrong goes wrong here. */
        void again(RenderPassDescriptor p);

        /** The picture is left for a moment, its depth can be read. */
        void leave();

        /** Back into the same picture: viewport, scissor and pipelines as before, everything written is ready to be drawn from. */
        void enter();
    }

    /** What the command encoder tells and does (mixin/vulkan). */
    public interface Encoder {
        /** Everything recorded so far is finished before what comes next; the buffer to record into. */
        VkCommandBuffer antimatter$commands();

        RenderPassDescriptor antimatter$pass();
    }

    /** The world's picture while a shader pack draws it (Antimatter Shaders): another pass, and a depth with far at 1. */
    public interface Picture {
        /** Ends the real pass; what it drew is finished. */
        void end();

        long depthView();

        int width();

        int height();

        /** The same pass goes on. */
        void resume();
    }

    /** Set by Antimatter Shaders from the beginning to the end of its world pass, else null. */
    public static Picture picture;

    private static final String HEAD = """
            #version 450
            layout(push_constant) uniform P { mat4 m; ivec4 block; vec4 frac; ivec4 a; } p;
            struct Cmd { uint count; uint shown; uint first; int vertex; uint info; };
            layout(std430, binding = 0) readonly buffer Given { Cmd given[]; };
            layout(std430, binding = 1) buffer Out { Cmd put[]; };
            layout(std430, binding = 2) readonly buffer Infos { int info[]; };
            struct Who { uint slot; uint sides; uint low; uint high; };
            layout(std430, binding = 3) readonly buffer Whos { Who who[]; };
            layout(std430, binding = 4) buffer Seen { uint seen[]; };
            layout(std430, binding = 5) buffer Cells { float cell[]; };
            layout(binding = 6) uniform sampler2D depth;
            layout(std430, binding = 7) buffer State { uint n[]; };
            """;
    /**
     * One command into the list of a step. In the first step all of them stay in their places, switched on or off, so land
     * is drawn from near to far as before. In the second one nearly all are off, and also a draw of nothing takes its
     * time: where the card can count, only those that are drawn are written there, close together.
     */
    private static final String PUT = """
            void draw(uint i, uint step, bool shown) {
                Cmd c = given[i];
                c.shown = shown ? 1u : 0u;
                uint to = step * uint(p.a.z) + i;
                if (step == 1u && (p.block.w & 4) != 0) {
                    if (!shown) return;
                    uint group = who[i].sides >> 16;
                    to += n[STARTS + group] + atomicAdd(n[group], 1u) - i;
                }
                put[to] = c;
            }
            """;
    /** The corners of the box around a run of faces, as the picture shows them. */
    private static final String BOX = """
            /** The outermost number stands for "further out than the numbers go" (a model of a mod): then there is no edge on that side. */
            vec3 corner(uint c, uint last, float away) {
                uvec3 at = uvec3(c & 255u, c >> 8 & 255u, c >> 16 & 255u);
                return mix(vec3(at) / 8.0 - 2.0, vec3(away), equal(at, uvec3(last)));
            }
            vec4 spot[8];
            /** False: all of it lies beyond one edge of the picture. */
            bool inside(uint i) {
                uint at = given[i].info * WORDS;
                vec3 low = corner(who[i].low, 0u, -1024.0), box = corner(who[i].high, 255u, 1024.0) - low + 2.0 * p.frac.w;
                vec3 from = vec3(ivec3(info[at], info[at + 1u], info[at + 2u]) - p.block.xyz) - p.frac.xyz + low - p.frac.w;
                bvec4 beyond = bvec4(true);
                for (int k = 0; k < 8; k++) {
                    vec4 v = p.m * vec4(from + box * vec3(k & 1, k >> 1 & 1, k >> 2), 1.0);
                    float edge = v.w + abs(v.w) * 0.0005;
                    beyond = bvec4(beyond.x && v.x > edge, beyond.y && -v.x > edge, beyond.z && v.y > edge, beyond.w && -v.y > edge);
                    spot[k] = v;
                }
                return !any(beyond);
            }
            """;
    /**
     * The runs of faces seen in the frame before are drawn at once. A face with holes may lie exactly on a solid one (the
     * green on the sides of a grass block) and has to be drawn after it. Where such a solid run was not seen before, the
     * run with holes is marked: should the second step draw the solid one, it draws the other once more on top.
     * Faces whose holes move with their texture (kelp, fire) wait for the second step in a frame that looks at the depth:
     * what is found hidden then lies behind land that does not change, so the answer holds for every picture of the texture.
     */
    private static final String START = HEAD + BOX + PUT + """
            layout(local_size_x = 64) in;
            void main() {
                uint i = gl_GlobalInvocationID.x;
                if (i >= uint(p.a.z)) return;
                uint slot = who[i].slot, sides = who[i].sides & 0x7fffu, solid = (who[i].low >> 24) | (who[i].high >> 24) << 8;
                bool waits = (who[i].sides & MOVES) != 0u && (p.block.w & 8) != 0;
                bool shown = !waits && (seen[slot] & sides) != 0u && inside(i), twice = (slot & 1u) != 0u && (solid & sides & ~seen[slot - 1u]) != 0u;
                n[DRAWN + i] = (shown ? 1u : 0u) | (twice ? 2u : 0u);
                draw(i, 0u, shown);
            }
            """;
    /** The farthest depth (far is 0 here) of every 4 by 4 pixels, of 4 by 4 of those cells, and of 4 by 4 of these. One group does 64 by 64 pixels. */
    private static final String CELLS = HEAD + """
            layout(local_size_x = 8, local_size_y = 8) in;
            shared uint coarse[16], whole;
            void main() {
                uint me = gl_LocalInvocationIndex;
                if (me < 16u) coarse[me] = 0xffffffffu;
                if (me == 0u) whole = 0xffffffffu;
                memoryBarrierShared();
                barrier();
                ivec2 size = (p.a.xy + 3) / 4, size1 = (size + 3) / 4, size2 = (size1 + 3) / 4;
                vec2 one = 1.0 / vec2(p.a.xy);
                float far = 1.0;
                bool any0 = false;
                for (int k = 0; k < 4; k++) {
                    ivec2 c = ivec2(gl_GlobalInvocationID.xy) * 2 + ivec2(k & 1, k >> 1);
                    if (any(greaterThanEqual(c, size))) continue;
                    float m = 1.0;
                    for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) {
                        vec4 g = textureGather(depth, vec2(c * 4 + ivec2(x, y) * 2 + 1) * one);
                        if ((p.block.w & 1) != 0) g = 1.0 - g;
                        m = min(m, min(min(g.x, g.y), min(g.z, g.w)));
                    }
                    cell[c.y * size.x + c.x] = m;
                    far = min(far, m);
                    any0 = true;
                }
                if (any0) {
                    atomicMin(coarse[gl_LocalInvocationID.y / 2u * 4u + gl_LocalInvocationID.x / 2u], floatBitsToUint(far));
                    atomicMin(whole, floatBitsToUint(far));
                }
                memoryBarrierShared();
                barrier();
                int start = size.x * size.y;
                if (me < 16u) {
                    ivec2 c = ivec2(gl_WorkGroupID.xy) * 4 + ivec2(me & 3u, me >> 2);
                    if (all(lessThan(c, size1))) cell[start + c.y * size1.x + c.x] = uintBitsToFloat(coarse[me]);
                }
                if (me == 0u) cell[start + size1.x * size1.y + int(gl_WorkGroupID.y) * size2.x + int(gl_WorkGroupID.x)] = uintBitsToFloat(whole);
            }
            """;
    /** Which boxes a pixel could show. Those not drawn yet are drawn now; hidden water is not drawn at all. */
    private static final String TEST = HEAD + BOX + PUT + """
            layout(local_size_x = 64) in;
            bool open() {
                float near = 0.0;
                vec2 lo = vec2(2.0), hi = vec2(-2.0);
                for (int k = 0; k < 8; k++) {
                    vec4 v = spot[k];
                    if (v.w < 0.05) return true;
                    vec3 n = v.xyz / v.w;
                    lo = min(lo, n.xy);
                    hi = max(hi, n.xy);
                    near = max(near, n.z);
                }
                ivec2 most = p.a.xy - 1;
                ivec2 from = clamp(ivec2(floor((clamp(lo, -2.0, 2.0) * 0.5 + 0.5) * vec2(p.a.xy) - 0.02)), ivec2(0), most);
                ivec2 to = clamp(ivec2(floor((clamp(hi, -2.0, 2.0) * 0.5 + 0.5) * vec2(p.a.xy) + 0.02)), ivec2(0), most);
                ivec2 size[3];
                size[0] = (p.a.xy + 3) / 4;
                size[1] = (size[0] + 3) / 4;
                size[2] = (size[1] + 3) / 4;
                int start = size[0].x * size[0].y + size[1].x * size[1].y;
                // From large cells to small ones: most of what is hidden lies behind a few large cells already, and the small ones have the last word.
                for (int level = 2; level >= 0; level--) {
                    ivec2 c0 = from >> (level * 2 + 2), c1 = to >> (level * 2 + 2);
                    if (any(greaterThan(c1 - c0, ivec2(15)))) return true;
                    bool seen = false;
                    for (int y = c0.y; y <= c1.y && !seen; y++) for (int x = c0.x; x <= c1.x && !seen; x++) seen = cell[start + y * size[level].x + x] <= near;
                    if (!seen) return false;
                    if (level > 0) start -= size[level - 1].x * size[level - 1].y;
                }
                return true;
            }
            void main() {
                uint i = gl_GlobalInvocationID.x;
                if (i >= uint(p.a.w)) return;
                bool in0 = inside(i), shows = in0 && open();
                if (i < uint(p.a.z)) {
                    draw(i, 1u, shows && (n[DRAWN + i] != 1u || (p.block.w & 2) != 0));
                    if (shows) atomicOr(seen[who[i].slot], who[i].sides & 0x7fffu);
                    else if (in0) atomicAnd(seen[who[i].slot], ~(who[i].sides & 0x7fffu));
                } else {
                    Cmd c = given[i];
                    c.shown = shows ? 1u : 0u;
                    put[uint(p.a.z) + i] = c;
                }
            }
            """;

    private static final int START_ = 0, CELLS_ = 1, TEST_ = 2;
    /**
     * The state buffer: how many commands each group of the second step has, where a group's commands begin, and for every
     * command whether the first step drew it (1) and whether it lies on something solid that was not there (2).
     */
    static final int GROUPS = 256;
    /** Next to the sides of a run: its holes move. */
    static final int MOVES = 1 << 15;
    private static final int STARTS = GROUPS, DRAWN = GROUPS * 2;
    private static Card card;
    /** 0: not asked for yet, 1: the shaders are being made, 2: ready, 3: not here. */
    private static int state;
    private static GpuBuffer seenBuffer, cellBuffer;
    private static int seenRoom;

    // ---- this list
    /** What a frame does: it draws the list it has, puts the last answer into it, or looks at the depth. */
    static final int NONE = 0, REPEAT = 1, LOOK = 2;
    /**
     * -1: a look was begun and not finished, 0: the whole list is drawn, 1: looked once, 2: that answer stands in the
     * first step's list, 3: looked again, 4: and again, 5: the final answer stands there. While the picture stays the
     * same nothing has to be done in 2 and 5: what the look found hidden owns no pixel, so without it the depth is the same.
     */
    private static int stage, next, calm;
    private static boolean started, late, looking;
    private static int opaque, total;
    private static GpuBuffer all, out, infos, whos, stateBuffer;
    private static final Long2IntOpenHashMap places = new Long2IntOpenHashMap();
    private static boolean countable, counted;
    private static final Matrix4f matrix = new Matrix4f();
    private static double eyeX, eyeY, eyeZ;
    private static int look, lookedW, lookedH;
    /** Counts new pictures of moving textures: holes in fire or kelp may open (AtlasFramesMixin). */
    private static volatile int textures;

    private static long frames, looks, repeats, kept;
    private static String why = "not used yet";

    private Occlusion() {
    }

    /** Every tick: the shaders are made while the title screen is up, not in the first picture of a world. Render thread. */
    public static void warm() {
        if (state < 2) on();
    }

    /** Whether draw lists are to be made for two steps. Render thread. */
    static boolean on() {
        if (!Feature.TERRAIN_OCCLUSION.on() || state == 3) return false;
        if (state == 0) {
            try {
                state = setUp() ? 1 : 3;
            } catch (Throwable t) {
                fail(t);
            }
        }
        if (state == 1) {
            try {
                if (card.make(new String[]{"start", "cells", "test"}, new String[]{numbers(START), CELLS, numbers(TEST)})) {
                    why = "on";
                    state = 2;
                    Log.info("Terrain occlusion: land behind land is left out, decided on the graphics card in the same frame");
                }
            } catch (Throwable t) {
                fail(t);
            }
        }
        return state == 2;
    }

    /** The picture is not one this can work with (other mods may change it): no error, land is drawn as a whole. */
    static final class Aside extends RuntimeException {
        Aside(String why) {
            super(why, null, false, false);
        }
    }

    /** Any error: the test is off for this session, land is drawn as a whole. */
    static void fail(Throwable t) {
        state = 3;
        if (t instanceof Aside) {
            why = "off: " + t.getMessage();
            Guard.disable(Feature.TERRAIN_OCCLUSION, t.getMessage());
            return;
        }
        why = "off after an error";
        Guard.fail(Feature.TERRAIN_OCCLUSION, t);
    }

    /** A texture of the block atlas got its next picture. Any thread. */
    public static void textures() {
        textures++;
    }

    /** How often that happened. */
    static int pictures() {
        return textures;
    }

    /** Another list: all of it is drawn. */
    static void fresh() {
        stage = 0;
        if (card != null) card.counts(null, places, null);
    }

    /** Whether this frame draws the whole list as it was sent. */
    static boolean whole() {
        return stage == 0;
    }

    /**
     * Another list is there for the shaders: where the commands of each group begin. The buffer for the two steps holds the
     * first step's commands, as many for the second step, then water's.
     */
    static void list(int[] starts, int groups, int opaqueCount) {
        long need = (DRAWN + opaqueCount) * 4L;
        if (stateBuffer == null || stateBuffer.size() < need) {
            if (stateBuffer != null) stateBuffer.close();
            stateBuffer = null;
            stateBuffer = RenderSystem.getDevice().createBuffer(() -> "Antimatter two steps", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_INDIRECT_PARAMETERS | STORAGE, Math.max(need * 2, 65536));
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer b = stack.malloc(groups * 4);
            places.clear();
            for (int g = 0; g < groups; g++) {
                b.putInt(g * 4, starts[g]);
                if (starts[g] < 0) continue; // an empty group begins where another one does
                places.put((opaqueCount + starts[g]) * 20L, g);
            }
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(stateBuffer.slice(STARTS * 4L, groups * 4L), b);
        }
        countable = card.counted() && opaqueCount <= RenderSystem.getDevice().getDeviceInfo().limits().maxDrawIndirectDrawCount();
    }

    private static boolean setUp() {
        if (vulkan() && net.minecraft.util.Util.getPlatform() == net.minecraft.util.Util.OS.OSX) {
            // MoltenVK has no indirect draws of several sections at once: it sends one call for each, also for those the test left out, and twice in two steps.
            why = "not on macOS";
            Log.info("Terrain occlusion: not used with Vulkan on macOS; land is drawn in one step");
            return false;
        }
        card = vulkan() ? new VulkanCard() : new GlCard();
        if (card.setUp()) return true;
        why = card.why();
        Log.info("Terrain occlusion: " + why + "; land is drawn in one step");
        return false;
    }

    private static String numbers(String text) {
        return text.replace("WORDS", DynamicGpuData.CHUNK_SECTION_UBO_SIZE / 4 + "u").replace("GROUPS", GROUPS + "u").replace("STARTS", STARTS + "u").replace("DRAWN", DRAWN + "u").replace("MOVES", MOVES + "u");
    }

    private static int api;

    /** Whether the game draws with Vulkan. */
    public static boolean vulkan() {
        if (api == 0) api = ((FrontendCommandEncoder) RenderSystem.getDevice().createCommandEncoder()).backend() instanceof VulkanCommandEncoder ? 1 : 2;
        return api == 1;
    }

    static boolean worth(int opaqueCommands) {
        return opaqueCommands >= FEW;
    }

    /**
     * What this frame has to do. The view is compared exactly; {@code how} stands for everything else that decides
     * where land has holes (texture filter, wireframe, atlas).
     */
    static int plan(Matrix4f projectionAndView, Vec3 camera, int how, int commands) {
        boolean same = rests(projectionAndView, camera, how) > 0;
        frames++;
        if (ShaderBridge.packActive()) { // leaves wave, and what is drawn elsewhere (shadows) must not rest on an old answer
            OcclusionGate.stop();
            next = 1;
            return LOOK;
        }
        boolean wanted = OcclusionGate.frame(calm < 2 * CALM, commands);
        if (stage <= 0 || !same) {
            // A resting view is looked at in any case: the answer is kept.
            if (wanted || same && calm >= 2 * CALM) {
                next = 1;
                return LOOK;
            }
            fresh();
            return NONE;
        }
        switch (stage) {
            case 1, 4 -> {
                stage++;
                return REPEAT;
            }
            case 2, 3 -> {
                if (stage == 2 && calm < CALM) break;
                next = stage + 1;
                return LOOK;
            }
            default -> { }
        }
        kept++;
        return NONE;
    }

    /** For how many frames the view has been exactly the same. Once in every frame. */
    static int rests(Matrix4f projectionAndView, Vec3 camera, int how) {
        if (projectionAndView.equals(matrix) && camera.x == eyeX && camera.y == eyeY && camera.z == eyeZ && how == look) return ++calm;
        matrix.set(projectionAndView);
        eyeX = camera.x;
        eyeY = camera.y;
        eyeZ = camera.z;
        look = how;
        return calm = 0;
    }

    // ---- lists the processor writes (Direct): a resting view is asked about once
    private static GpuBuffer answer;
    private static long questions, saved, looked;

    /**
     * Inside the picture, when all land but the runs with moving holes is in it: the card notes which runs of the list a
     * pixel could show. Nothing is drawn differently in this frame, so this costs one look and is exact at any time.
     */
    static void ask() {
        RenderPassDescriptor p = card.pass();
        GpuTextureView depth = p.depthAttachment().textureView();
        if (depth.texture().getFormat().hasStencilAspect()) throw new Aside("the depth of the picture holds a stencil too");
        int w = depth.getWidth(0), h = depth.getHeight(0);
        room(w, h);
        late = true;
        counted = looking = false;
        card.again(p);
        card.leave();
        card.bind(buffers(), depth);
        run(CELLS_, groups(w, 64), groups(h, 64), w, h);
        card.next();
        run(TEST_, groups(total, 64), 1, w, h);
        card.read(out, opaque * 20L, answer, total * 20L);
        card.enter();
        late = false;
        questions++;
    }

    private static void lists(GpuBuffer commands, GpuBuffer steps, GpuBuffer sections, GpuBuffer boxes, int opaqueCount, int totalCount, int rowsKnown) {
        all = commands;
        out = steps;
        infos = sections;
        whos = boxes;
        opaque = opaqueCount;
        total = totalCount;
        if (seenBuffer == null || seenRoom < rowsKnown * 2) {
            if (seenBuffer != null) seenBuffer.close();
            seenBuffer = null;
            seenRoom = Math.max(32768, rowsKnown * 4);
            GpuBuffer b = buffer("Antimatter seen sections", seenRoom * 4L);
            ByteBuffer none = MemoryUtil.memCalloc(seenRoom * 4);
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(b.slice(), none);
            MemoryUtil.memFree(none);
            seenBuffer = b;
        }
        if (cellBuffer == null) cellBuffer = buffer("Antimatter depth cells", 4096);
    }

    /** Enough cells for a picture of that size. */
    private static void room(int w, int h) {
        int w0 = groups(w, CELL), h0 = groups(h, CELL), w1 = groups(w0, 4), h1 = groups(h0, 4), w2 = groups(w1, 4), h2 = groups(h1, 4);
        long need = (w0 * (long) h0 + w1 * (long) h1 + w2 * (long) h2) * 4;
        if (cellBuffer.size() >= need) return;
        GpuBuffer more = buffer("Antimatter depth cells", need);
        cellBuffer.close();
        cellBuffer = more;
    }

    /** Before the picture begins: the first step's list, made of what was seen last time. */
    static void begin(int plan, GpuBuffer commands, GpuBuffer steps, GpuBuffer sections, GpuBuffer boxes, int opaqueCount, int totalCount, int rowsKnown) {
        started = late = false;
        lists(commands, steps, sections, boxes, opaqueCount, totalCount, rowsKnown);
        // A shader pack's pass draws in its own way: there every command stays in its place.
        counted = countable && !ShaderBridge.packActive();
        card.counts(counted ? out : null, places, stateBuffer);
        card.begin();
        looking = plan == LOOK;
        if (counted && looking) card.clear(stateBuffer, 0, GROUPS * 4);
        card.bind(buffers(), null);
        run(START_, groups(opaque, 64), 1, 0, 0);
        card.drawable();
        if (plan == LOOK) {
            stage = -1;
            started = true;
            looks++;
        } else {
            repeats++;
        }
    }

    static GpuBuffer buffer(String name, long size) {
        return RenderSystem.getDevice().createBuffer(() -> name, GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC | STORAGE, size);
    }

    private static int groups(int n, int size) {
        return (n + size - 1) / size;
    }

    /**
     * Inside the picture, after the first step: its depth is looked at, and the second step's list is ready. False: there
     * is no second step. Everything that can go wrong comes before the picture is interrupted.
     */
    static boolean second() {
        if (ShaderBridge.packActive() && picture == null) throw new Aside("the shader pack supplies no depth");
        RenderPassDescriptor p = card.pass();
        if (p == null || p.depthAttachment() == null) throw new Aside("this pass has no depth attachment");
        GpuTextureView depth = p.depthAttachment().textureView();
        int w = picture != null ? picture.width() : depth.getWidth(0), h = picture != null ? picture.height() : depth.getHeight(0);
        // An answer that stands in the commands is one for a picture of that size.
        if (!started && (stage <= 0 || w == lookedW && h == lookedH)) return false;
        if (picture == null && depth.texture().getFormat().hasStencilAspect()) throw new Aside("the depth of the picture holds a stencil too");
        late = !started;
        started = false;
        room(w, h);
        card.again(p);
        card.leave();
        if (late && counted) card.clear(stateBuffer, 0, GROUPS * 4);
        card.bind(buffers(), depth);
        run(CELLS_, groups(w, 64), groups(h, 64), w, h);
        card.next();
        run(TEST_, groups(total, 64), 1, w, h);
        card.enter();
        lookedW = w;
        lookedH = h;
        stage = late ? 3 : next; // the list of a resting view was drawn with its moving holes: look again without them
        return true;
    }

    private static GpuBuffer[] buffers() {
        return new GpuBuffer[]{all, out, infos, whos, seenBuffer, cellBuffer, stateBuffer};
    }

    private static void run(int program, int groupsX, int groupsY, int w, int h) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer p = stack.malloc(PUSH);
            matrix.get(0, p);
            int x = (int) Math.floor(eyeX), y = (int) Math.floor(eyeY), z = (int) Math.floor(eyeZ);
            p.putInt(64, x).putInt(68, y).putInt(72, z).putInt(76, (picture != null ? 1 : 0) | (late ? 2 : 0) | (counted ? 4 : 0) | (looking ? 8 : 0));
            p.putFloat(80, (float) (eyeX - x)).putFloat(84, (float) (eyeY - y)).putFloat(88, (float) (eyeZ - z)).putFloat(92, 0.01F);
            p.putInt(96, w).putInt(100, h).putInt(104, opaque).putInt(108, total);
            card.run(program, p, groupsX, groupsY);
        }
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Terrain occlusion: %s; of %d frames %d looked at the depth, %d took the last answer over, %d had it already; %d resting views asked about, %d of %d runs hidden there; %s", Feature.TERRAIN_OCCLUSION.on() ? why : "off", frames, looks, repeats, kept, questions, saved, looked, OcclusionGate.stats());
    }
}
