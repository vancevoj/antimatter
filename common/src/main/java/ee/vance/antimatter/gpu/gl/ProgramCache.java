package ee.vance.antimatter.gpu.gl;

import com.mojang.blaze3d.shaders.Shader;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL41C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Big GL programs kept on disk as the driver's own binaries (GL_ARB_get_program_binary, core in GL 4.1): a program the
 * driver linked once (a shader pack's, the terrain variants made from it) is loaded next time instead of compiled
 * again. Keyed by the driver (vendor, renderer, version) and the exact sources and attribute bindings; a binary the
 * driver refuses (another driver build, a damaged file) is deleted and the program compiled as before, so what runs is
 * always what the driver would have compiled from that source.
 *
 * <p>Two users: {@code ShaderInstance}s whose names ask for it (the terrain variants, a shader host's own instances;
 * their shader compiles wait for the link, see the progcache mixins), and a host's raw programs through
 * {@code ShaderBridge.loadProgram/saveProgram}. Render thread; files are written and pruned on an IO thread.
 *
 * <p>GL only. Vulkan's counterpart is a pipeline cache (VkPipelineCache), which renderpearl would own.
 */
public final class ProgramCache {
    private static final int MAGIC = 0x414D5042; // "AMPB"
    /** The folder is pruned (oldest first) above this size. */
    private static final long MAX_BYTES = 256L << 20;

    private static final java.util.concurrent.atomic.AtomicInteger TMP = new java.util.concurrent.atomic.AtomicInteger();

    private static int state; // 0 not checked, 1 on, -1 off
    private static String driver;
    private static Path dir;
    /** Shader objects whose compile waits for their program's link (the binary may make it unnecessary). */
    private static final IntOpenHashSet DEFERRED = new IntOpenHashSet();
    private static int loaded;
    private static int compiled;
    private static int refused;

    private ProgramCache() {
    }

    /** The cache is usable on this driver (render thread). */
    public static boolean on() {
        if (state == 0) {
            init();
        }
        return state > 0 && Feature.SHADER_CACHE.on();
    }

    private static void init() {
        state = -1;
        if (!Feature.SHADER_CACHE.on()) {
            return;
        }
        try {
            GLCapabilities caps = GL.getCapabilities();
            if (!caps.OpenGL41 && !caps.GL_ARB_get_program_binary) {
                return;
            }
            if (GL11C.glGetInteger(GL41C.GL_NUM_PROGRAM_BINARY_FORMATS) <= 0) {
                Log.info("Program cache: the driver keeps no program binaries, off");
                return;
            }
            driver = GL11C.glGetString(GL11C.GL_VENDOR) + "\n" + GL11C.glGetString(GL11C.GL_RENDERER) + "\n" + GL11C.glGetString(GL11C.GL_VERSION)
                    + "\n" + GL11C.glGetString(GL20C.GL_SHADING_LANGUAGE_VERSION);
            dir = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("programs");
            Files.createDirectories(dir);
            state = 1;
            net.minecraft.Util.ioPool().execute(ProgramCache::prune);
        } catch (Throwable t) {
            Guard.fail(Feature.SHADER_CACHE, t);
        }
    }

    /** Key of a program on this driver: the sources and bindings that decide what it compiles to. */
    public static String key(String... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(driver.getBytes(StandardCharsets.UTF_8));
            for (String p : parts) {
                md.update((byte) 0);
                if (p != null) {
                    md.update(p.getBytes(StandardCharsets.UTF_8));
                }
            }
            return HexFormat.of().formatHex(md.digest(), 0, 20);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Links {@code program} from the cached binary of {@code key}: true when it is linked, false to compile it. */
    public static boolean load(int program, String key) {
        Path f = dir.resolve(key + ".bin");
        byte[] bytes;
        try {
            if (!Files.isRegularFile(f)) {
                return false;
            }
            bytes = Files.readAllBytes(f);
        } catch (IOException e) {
            return false;
        }
        if (!accept(program, bytes)) {
            drop(f);
            return false;
        }
        loaded++;
        net.minecraft.Util.ioPool().execute(() -> {
            try {
                Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis())); // pruning drops the least used
            } catch (IOException ignored) {
                // pruned meanwhile
            }
        });
        return true;
    }

    /** Links {@code program} from a binary as {@link #binary} makes it; false when it is damaged or the driver refuses it. */
    private static boolean accept(int program, byte[] bytes) {
        ByteBuffer in = ByteBuffer.wrap(bytes);
        if (bytes.length < 12 || in.getInt() != MAGIC) {
            return false;
        }
        int format = in.getInt();
        int len = in.getInt();
        if (len != bytes.length - 12) {
            return false;
        }
        ByteBuffer data = MemoryUtil.memAlloc(len);
        try {
            data.put(bytes, 12, len).flip();
            GL41C.glProgramBinary(program, format, data);
        } finally {
            MemoryUtil.memFree(data);
        }
        if (GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS) == 0) {
            refused++; // another driver build (the key has its version, so rare) or a damaged file
            return false;
        }
        return true;
    }

    /** Before linking a program whose binary will be saved: some drivers keep it only when asked first. */
    public static void retrievable(int program) {
        GL41C.glProgramParameteri(program, GL41C.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GL11C.GL_TRUE);
    }

    /** After a successful link: the program's binary goes to disk (written on an IO thread). */
    public static void save(int program, String key) {
        compiled++;
        byte[] file = binary(program);
        if (file != null) {
            store(key, file);
        }
    }

    private static void store(String key, byte[] file) {
        Path f = dir.resolve(key + ".bin");
        net.minecraft.Util.ioPool().execute(() -> write(f, file));
    }

    /** A linked program as the driver keeps it, with our header; null when it gives none. */
    private static byte[] binary(int program) {
        int len = GL20C.glGetProgrami(program, GL41C.GL_PROGRAM_BINARY_LENGTH);
        if (len <= 0) {
            return null;
        }
        byte[] out = new byte[12 + len];
        ByteBuffer data = MemoryUtil.memAlloc(len);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer got = stack.mallocInt(1);
            IntBuffer format = stack.mallocInt(1);
            GL41C.glGetProgramBinary(program, got, format, data);
            int n = got.get(0);
            if (n <= 0 || n > len) {
                return null;
            }
            ByteBuffer o = ByteBuffer.wrap(out);
            o.putInt(MAGIC).putInt(format.get(0)).putInt(n);
            data.get(out, 12, n);
            return n == len ? out : java.util.Arrays.copyOf(out, 12 + n);
        } finally {
            MemoryUtil.memFree(data);
        }
    }

    private static void write(Path f, byte[] bytes) {
        try {
            // a name of its own: the same program may be written twice at the same time
            Path tmp = f.resolveSibling(f.getFileName() + "." + ProcessHandle.current().pid() + "-" + TMP.incrementAndGet() + ".tmp");
            Files.write(tmp, bytes);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Log.warn("Program cache: " + f.getFileName() + " not written: " + e);
        }
    }

    private static void drop(Path f) {
        try {
            Files.deleteIfExists(f);
        } catch (IOException ignored) {
            // read only folder: the program compiles as before
        }
    }

    /** Oldest files go while the folder holds more than {@link #MAX_BYTES}. */
    private static void prune() {
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> all = s.toList();
            for (Path p : all) { // left by a game that ended in the middle of writing one
                if (p.getFileName().toString().endsWith(".tmp") && Files.getLastModifiedTime(p).toMillis() < System.currentTimeMillis() - 3_600_000L) Files.deleteIfExists(p);
            }
            List<Path> files = new ArrayList<>(all.stream().filter(p -> p.getFileName().toString().endsWith(".bin")).toList());
            long total = 0;
            for (Path p : files) {
                total += Files.size(p);
            }
            if (total <= MAX_BYTES) {
                return;
            }
            files.sort((a, b) -> {
                try {
                    return Files.getLastModifiedTime(a).compareTo(Files.getLastModifiedTime(b));
                } catch (IOException e) {
                    return 0;
                }
            });
            for (Path p : files) {
                if (total <= MAX_BYTES * 3 / 4) {
                    break;
                }
                total -= Files.size(p);
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            Log.warn("Program cache: pruning failed: " + e);
        }
    }

    // ---------------------------------------------------------------- ShaderInstance programs (progcache mixins)

    /** {@code Program.compileShaderInternal}: this shader's compile waits for its program's link. */
    public static boolean defer(String programName) {
        if (programName == null || !on()) {
            return false;
        }
        if (programName.startsWith("antimatter:terrain/")) {
            return true;
        }
        var host = ee.vance.antimatter.api.ShaderBridge.host();
        return host != null && host.cacheable(programName);
    }

    public static void deferred(int shader) {
        DEFERRED.add(shader);
    }

    public static boolean isDeferred(int shader) {
        return DEFERRED.contains(shader);
    }

    /** A shader object is deleted: its id may come back for another one. */
    public static void deleted(int shader) {
        DEFERRED.remove(shader);
    }

    /**
     * {@code ProgramManager.linkShader} for an instance whose shader compiles were deferred: linked from the cache, or
     * compiled and linked now and then saved. False when nothing of it was deferred (vanilla's link runs).
     *
     * @throws IllegalStateException a shader does not compile (vanilla's message, from the link instead of the compile)
     */
    public static boolean link(Shader shader, int vs, int fs, List<String> attributes) {
        boolean dv = DEFERRED.contains(vs);
        boolean df = DEFERRED.contains(fs);
        if (!dv && !df) {
            return false;
        }
        int program = shader.getId();
        shader.attachToProgram();
        String key = null;
        if (on()) {
            try {
                key = instanceKey(attributes, GL20C.glGetShaderSource(vs), GL20C.glGetShaderSource(fs));
                if (ready(program, key) || load(program, key)) {
                    return true; // its shader objects stay uncompiled: only their source is ever read again
                }
            } catch (Throwable t) {
                Guard.fail(Feature.SHADER_CACHE, t);
                key = null;
            }
        }
        // compile now: both issued before either status is read (drivers with parallel compiles overlap them)
        if (dv) {
            GL20C.glCompileShader(vs);
        }
        if (df) {
            GL20C.glCompileShader(fs);
        }
        if (dv) {
            check(vs, "vertex", shader.getVertexProgram().getName());
        }
        if (df) {
            check(fs, "fragment", shader.getFragmentProgram().getName());
        }
        if (key != null) {
            retrievable(program);
        }
        GL20C.glLinkProgram(program);
        if (GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS) == 0) {
            Log.warn("Error encountered when linking program containing VS " + shader.getVertexProgram().getName() + " and FS "
                    + shader.getFragmentProgram().getName() + ". Log output:\n" + GL20C.glGetProgramInfoLog(program, 32768));
        } else if (key != null) {
            try {
                save(program, key);
            } catch (Throwable t) {
                Guard.fail(Feature.SHADER_CACHE, t);
            }
        }
        return true;
    }

    private static void check(int shader, String type, String name) {
        DEFERRED.remove(shader);
        if (GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) == 0) {
            String log = GL20C.glGetShaderInfoLog(shader, 32768).trim();
            throw new IllegalStateException("Couldn't compile " + type + " program (" + name + ") : " + log);
        }
    }

    // ---------------------------------------------------------------- programs started before they are needed

    /** The key {@link #link} asks for: the sources as the driver has them. A geometry stage has to show in the vertex source. */
    private static String instanceKey(List<String> attributes, String vsh, String fsh) {
        return key("instance", String.join(",", attributes), vsh, fsh);
    }

    /**
     * A program that a {@code ShaderInstance} will link soon from exactly these sources ({@link ProgramStarts}). {@code gsh}: a geometry stage
     * the instance gets when its stages are attached, or null. False when the driver keeps no binaries: nothing was started.
     */
    public static boolean startAhead(String vsh, String gsh, String fsh, List<String> attributes) {
        if (!on()) {
            return false;
        }
        STARTS.start(instanceKey(attributes, vsh, fsh), new ProgramStarts.Sources(vsh, gsh, fsh, null, List.copyOf(attributes)));
        return true;
    }

    /** The same for a raw program of a host under its own {@link #key}: {@link #ready} finds it. */
    public static boolean startAhead(String key, String vsh, String gsh, String fsh, String csh, List<String> attributes) {
        if (!on()) {
            return false;
        }
        STARTS.start(key, new ProgramStarts.Sources(vsh, gsh, fsh, csh, List.copyOf(attributes)));
        return true;
    }

    /** Links {@code program} from a binary that was made ahead and is in memory (waits for one that is being made): false when there is none. */
    public static boolean ready(int program, String key) {
        byte[] ahead = STARTS.need(key);
        return ahead != null && accept(program, ahead);
    }

    /** Once a frame: takes in what the driver has finished and returns how many it still works on. Never waits. */
    public static int pollAhead() {
        return state > 0 ? STARTS.poll() : 0;
    }

    /** What was started will not be needed any more. */
    public static void forgetAhead() {
        if (state > 0) {
            STARTS.forget();
        }
    }

    private static final ProgramStarts STARTS = new ProgramStarts(new ProgramStarts.Driver() {
        private static final int COMPLETION_STATUS = 0x91B1; // the same number in both extensions
        private int parallel; // 0 not asked, 1 yes, -1 no

        @Override
        public boolean parallel() {
            if (parallel == 0) {
                GLCapabilities caps = GL.getCapabilities();
                parallel = caps.GL_KHR_parallel_shader_compile || caps.GL_ARB_parallel_shader_compile ? 1 : -1;
                // NVIDIA's driver uses threads of its own only when it was told how many
                int n = Math.max(1, Math.min(12, Runtime.getRuntime().availableProcessors() / 2));
                if (caps.GL_KHR_parallel_shader_compile) {
                    org.lwjgl.opengl.KHRParallelShaderCompile.glMaxShaderCompilerThreadsKHR(n);
                } else if (caps.GL_ARB_parallel_shader_compile) {
                    org.lwjgl.opengl.ARBParallelShaderCompile.glMaxShaderCompilerThreadsARB(n);
                }
            }
            return parallel > 0;
        }

        @Override
        public int start(ProgramStarts.Sources s) {
            int program = GL20C.glCreateProgram();
            if (s.csh() != null) {
                stage(program, org.lwjgl.opengl.GL43C.GL_COMPUTE_SHADER, s.csh());
            } else {
                stage(program, GL20C.GL_VERTEX_SHADER, s.vsh());
                if (s.gsh() != null) {
                    stage(program, org.lwjgl.opengl.GL32C.GL_GEOMETRY_SHADER, s.gsh());
                }
                stage(program, GL20C.GL_FRAGMENT_SHADER, s.fsh());
            }
            for (int i = 0; i < s.attributes().size(); i++) {
                GL20C.glBindAttribLocation(program, i, s.attributes().get(i)); // as ShaderInstance does
            }
            retrievable(program);
            GL20C.glLinkProgram(program);
            return program;
        }

        private void stage(int program, int type, String source) {
            int s = GL20C.glCreateShader(type);
            GL20C.glShaderSource(s, source);
            GL20C.glCompileShader(s);
            GL20C.glAttachShader(program, s);
            GL20C.glDeleteShader(s); // goes with its program
        }

        @Override
        public boolean done(int program) {
            return GL20C.glGetProgrami(program, COMPLETION_STATUS) != 0;
        }

        /**
         * NVIDIA does the last part of the work inside the question for the status, up to a quarter of a second for one program, and holds a lock for the whole
         * process meanwhile: threads with contexts of their own, shared or not, stop the drawing thread just as long (measured, 29 programs
         * of Complementary). So it stays in the game's own context, and whoever can does it before the player is in the world.
         */
        @Override
        public byte[] take(int program) {
            byte[] b = GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS) == 0 ? null : binary(program);
            GL20C.glDeleteProgram(program);
            return b;
        }

        @Override
        public void drop(int program) {
            GL20C.glDeleteProgram(program);
        }

        @Override
        public boolean onDisk(String key) {
            return Files.isRegularFile(dir.resolve(key + ".bin"));
        }

        @Override
        public void save(String key, byte[] binary) {
            compiled++;
            store(key, binary);
        }

        @Override
        public long nanos() {
            return System.nanoTime();
        }
    });

    /** Programs this session loaded from disk, compiled and saved, and refused binaries. */
    public static String stats() {
        String ahead = STARTS.stats();
        return state > 0 ? loaded + " from disk, " + compiled + " compiled and saved" + (refused > 0 ? ", " + refused + " refused" : "")
                + (ahead == null ? "" : ", " + ahead) : "off";
    }
}
