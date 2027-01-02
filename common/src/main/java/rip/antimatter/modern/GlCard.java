package rip.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlSampler;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.lwjgl.opengl.ARBClearBufferObject;
import org.lwjgl.opengl.ARBComputeShader;
import org.lwjgl.opengl.ARBShaderImageLoadStore;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.NVTextureBarrier;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link Occlusion} on OpenGL. The game asks for OpenGL 3.3 only, but nearly every card of the last twelve years also has
 * compute shaders and storage buffers there, as extensions. Cards without them keep drawing land in one step.
 */
public final class GlCard implements Occlusion.Card {
    /** A texture unit the game's shaders do not reach; its last one, so its notes of what is bound stay right. */
    private static final int UNIT = 11;
    /** The picture that is being drawn (mixin/opengl). */
    static RenderPassDescriptor drawing;

    private final GlCommandEncoder encoder = (GlCommandEncoder) ((FrontendCommandEncoder) RenderSystem.getDevice().createCommandEncoder()).backend();
    private String why = "on";
    private int[] programs;
    private int[][] places;
    private Setting[] settings;
    private int frame;
    /** NVIDIA: to let the picture go and take it back costs ten microseconds there, one command says the same. */
    private boolean stays;
    /** Draws can read from memory how many commands they have. */
    private boolean counted;

    /** One member of the settings: 'm' a matrix, 'f' four floats, 'i' four whole numbers. */
    private record Setting(char kind, String name, int at) {
    }

    /** The picture that is being drawn. */
    public static void drawing(RenderPassDescriptor d) {
        drawing = d;
    }

    /** Whether the card can do it. */
    private String missing() {
        var c = GL.getCapabilities();
        if (!c.GL_ARB_compute_shader || !c.GL_ARB_shader_storage_buffer_object || !c.GL_ARB_shader_image_load_store) return "this graphics card has no compute shaders on OpenGL";
        if (!c.GL_ARB_clip_control) return "this graphics driver keeps depth in another way";
        var info = RenderSystem.getDevice().getDeviceInfo();
        if (info.limits().maxDrawIndirectDrawCount() <= 0 || !info.features().nonZeroFirstInstance()
                || info.hintsAndWorkarounds().multiDrawIndirectHasKnownIssues()) return "no indirect draws here";
        if (GL33C.glGetInteger(GL43C.GL_MAX_COMPUTE_SHADER_STORAGE_BLOCKS) < 7) return "too few storage buffers here";
        stays = c.GL_NV_texture_barrier && ((String) GL33C.glGetString(GL33C.GL_VENDOR)).toLowerCase(Locale.ROOT).contains("nvidia");
        counted = c.GL_ARB_indirect_parameters && c.GL_ARB_clear_buffer_object;
        return null;
    }

    @Override
    public boolean setUp() {
        String no = missing();
        if (no != null) why = no;
        return no == null;
    }

    /** One program a frame: only this thread can make them. */
    @Override
    public boolean make(String[] names, String[] sources) {
        if (programs == null) {
            programs = new int[sources.length];
            places = new int[sources.length][];
        }
        for (int i = 0; i < sources.length; i++) {
            if (programs[i] != 0) continue;
            make(i, names[i], sources[i]);
            return i == sources.length - 1;
        }
        return true;
    }

    private void make(int i, String name, String source) {
        int version = GL33C.glGetInteger(GL33C.GL_MAJOR_VERSION) * 10 + GL33C.glGetInteger(GL33C.GL_MINOR_VERSION);
        String head = version >= 43 ? "#version 430 core\n" : """
                #version 330 core
                #extension GL_ARB_compute_shader : require
                #extension GL_ARB_shader_storage_buffer_object : require
                #extension GL_ARB_shading_language_420pack : require
                #extension GL_ARB_gpu_shader5 : require
                """;
        Matcher m = Pattern.compile("layout\\(push_constant\\) uniform P \\{([^}]*)} p;").matcher(source);
        if (!m.find()) throw new IllegalStateException("no settings in the shader " + name);
        if (settings == null) settings = members(m.group(1));
        String text = m.replaceFirst("struct P {" + m.group(1) + "}; uniform P p;").replaceFirst("#version[^\n]*\n", Matcher.quoteReplacement(head))
                .replaceFirst("layout\\(binding = \\d+\\) uniform sampler2D", "uniform sampler2D");
        int p = program(name, text);
        places[i] = new int[settings.length];
        for (int k = 0; k < settings.length; k++) places[i][k] = GL33C.glGetUniformLocation(p, "p." + settings[k].name);
        int depth = GL33C.glGetUniformLocation(p, "depth");
        if (depth >= 0) {
            GL33C.glUseProgram(p);
            GL33C.glUniform1i(depth, UNIT);
            encoder.lastPipeline = null;
            GlLean.program(-1);
        }
        programs[i] = p;
    }

    private static Setting[] members(String text) {
        List<Setting> all = new ArrayList<>();
        int at = 0;
        for (String s : text.strip().split(";")) {
            String[] w = s.strip().split("\\s+");
            if (w.length != 2) continue;
            char kind = switch (w[0]) {
                case "mat4" -> 'm';
                case "vec4" -> 'f';
                case "ivec4" -> 'i';
                default -> throw new IllegalStateException("settings of a kind OpenGL's side does not know: " + s);
            };
            all.add(new Setting(kind, w[1], at));
            at += kind == 'm' ? 64 : 16;
        }
        return all.toArray(new Setting[0]);
    }

    private static int program(String name, String text) {
        int s = GL33C.glCreateShader(GL43C.GL_COMPUTE_SHADER), p = GL33C.glCreateProgram();
        GL33C.glShaderSource(s, text);
        GL33C.glCompileShader(s);
        if (GL33C.glGetShaderi(s, GL33C.GL_COMPILE_STATUS) == 0) throw new IllegalStateException(name + ": " + GL33C.glGetShaderInfoLog(s));
        GL33C.glAttachShader(p, s);
        GL33C.glLinkProgram(p);
        GL33C.glDeleteShader(s);
        if (GL33C.glGetProgrami(p, GL33C.GL_LINK_STATUS) == 0) throw new IllegalStateException(name + ": " + GL33C.glGetProgramInfoLog(p));
        return p;
    }

    @Override
    public String why() {
        return why;
    }

    @Override
    public void begin() {
    }

    @Override
    public RenderPassDescriptor pass() {
        return drawing;
    }

    @Override
    public void read(GpuBuffer from, long at, GpuBuffer to, long bytes) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean counted() {
        return counted;
    }

    @Override
    public void clear(GpuBuffer b, int from, int bytes) {
        GL33C.glBindBuffer(GL33C.GL_COPY_WRITE_BUFFER, ((GlBuffer) b).handle());
        ARBClearBufferObject.nglClearBufferSubData(GL33C.GL_COPY_WRITE_BUFFER, GL33C.GL_R32UI, from, bytes, GL33C.GL_RED_INTEGER, GL33C.GL_UNSIGNED_INT, 0);
        GL33C.glBindBuffer(GL33C.GL_COPY_WRITE_BUFFER, 0);
        next();
    }

    @Override
    public void counts(GpuBuffer commands, Long2IntOpenHashMap places, GpuBuffer numbers) {
        CountedDraws.set(commands == null ? 0 : ((GlBuffer) commands).handle(), places, commands == null ? 0 : ((GlBuffer) numbers).handle());
    }

    @Override
    public void again(RenderPassDescriptor p) {
    }

    /** The picture is let go, so that its depth is complete in memory when the shaders read it. */
    @Override
    public void leave() {
        if (stays) {
            NVTextureBarrier.glTextureBarrierNV();
            return;
        }
        frame = GlStateManager.getFrameBuffer(GL33C.GL_DRAW_FRAMEBUFFER);
        GlStateManager._glBindFramebuffer(GL33C.GL_FRAMEBUFFER, 0);
    }

    @Override
    public void enter() {
        drawable();
        if (!stays) GlStateManager._glBindFramebuffer(GL33C.GL_FRAMEBUFFER, frame);
    }

    @Override
    public void bind(GpuBuffer[] all, GpuTextureView depth) {
        for (int i = 0; i < all.length; i++) GL33C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, i < Occlusion.DEPTH ? i : i + 1, ((GlBuffer) all[i]).handle());
        if (depth == null) return;
        GlStateManager._activeTexture(GL33C.GL_TEXTURE0 + UNIT);
        GlStateManager._bindTexture(((GlTexture) depth.texture()).glId());
        GlLean.forget(UNIT);
        GL33C.glBindSampler(UNIT, ((GlSampler) RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)).getId());
    }

    @Override
    public void run(int program, ByteBuffer v, int x, int y) {
        GL33C.glUseProgram(programs[program]);
        encoder.lastPipeline = null;
        GlLean.program(-1); // the game binds its own program again
        long from = MemoryUtil.memAddress(v);
        for (int i = 0; i < settings.length; i++) {
            Setting s = settings[i];
            int place = places[program][i];
            if (place < 0) continue;
            if (s.kind == 'm') GL33C.nglUniformMatrix4fv(place, 1, false, from + s.at);
            else if (s.kind == 'f') GL33C.nglUniform4fv(place, 1, from + s.at);
            else GL33C.nglUniform4iv(place, 1, from + s.at);
        }
        ARBComputeShader.glDispatchCompute(x, y, 1);
    }

    @Override
    public void next() {
        ARBShaderImageLoadStore.glMemoryBarrier(GL43C.GL_SHADER_STORAGE_BARRIER_BIT);
    }

    @Override
    public void drawable() {
        ARBShaderImageLoadStore.glMemoryBarrier(GL43C.GL_SHADER_STORAGE_BARRIER_BIT | GL43C.GL_COMMAND_BARRIER_BIT | GL43C.GL_BUFFER_UPDATE_BARRIER_BIT);
    }
}
