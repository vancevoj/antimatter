package ee.vance.antimatter.modern;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.SpvModule;
import com.mojang.renderpearl.backend.opengl.GlConst;
import com.mojang.renderpearl.backend.opengl.GlDebugLabel;
import com.mojang.renderpearl.backend.opengl.GlProgram;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import org.lwjgl.opengl.GL33C;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * While the game loads it hands the driver one shader program after the other and asks for each at once whether it is
 * done, so the driver, which would make several side by side, never gets the chance. Here everything that is ready is
 * handed over first, and the questions come after that. Counts when the driver has not seen the programs before: the
 * first start, a new driver, another resource pack.
 */
public final class GlPrograms {
    private static final class Early {
        final CompiledRenderPipeline.CreateInfo info;
        final Map<SpvModule, String> texts;
        int program;
        int[] shaders;

        Early(CompiledRenderPipeline.CreateInfo info, Map<SpvModule, String> texts) {
            this.info = info;
            this.texts = texts;
        }
    }

    private static final Map<Map<SpvModule, String>, Early> waiting = new IdentityHashMap<>();
    private static final List<Early> ready = new ArrayList<>();
    private static int together;

    private GlPrograms() {
    }

    /** The texts of a program are there. Any thread. */
    public static void ready(CompiledRenderPipeline.CreateInfo info, Map<SpvModule, String> texts) {
        Early e = new Early(info, texts);
        synchronized (waiting) {
            waiting.put(texts, e);
            ready.add(e);
        }
    }

    /** Hands over everything that waits. */
    private static void send(GlStateManager state) {
        Early[] all;
        synchronized (waiting) {
            if (ready.isEmpty()) return;
            all = ready.toArray(new Early[0]);
            ready.clear();
        }
        together = Math.max(together, all.length);
        for (Early e : all) {
            e.program = GL33C.glCreateProgram();
            e.shaders = new int[e.info.shaders().size()];
            for (int i = 0; i < e.shaders.length; i++) {
                SpvModule m = e.info.shaders().get(i);
                int s = e.shaders[i] = GL33C.glCreateShader(GlConst.toGl(m.type()));
                state.glShaderSource(s, e.texts.get(m)); // the game's own way: it goes around a fault of a driver
                GL33C.glCompileShader(s);
                GL33C.glAttachShader(e.program, s);
            }
        }
        for (Early e : all) GL33C.glLinkProgram(e.program);
    }

    /** The finished program, or null: the game makes it itself (and says what is wrong with it). Render thread. */
    public static GlProgram take(Map<SpvModule, String> texts, GlStateManager state, GlDebugLabel labels) {
        send(state);
        Early e;
        synchronized (waiting) {
            e = waiting.remove(texts);
        }
        if (e == null) return null;
        boolean fine = GL33C.glGetProgrami(e.program, GL33C.GL_LINK_STATUS) != 0 && !GL33C.glGetProgramInfoLog(e.program).contains("Failed for unknown reason");
        for (int s : e.shaders) GL33C.glDeleteShader(s);
        if (!fine) {
            GL33C.glDeleteProgram(e.program);
            return null;
        }
        GlProgram p = new GlProgram(e.program, e.info.name());
        p.setupBindGroupLayouts(state, e.info.uniforms());
        labels.applyLabel(p);
        return p;
    }
}
