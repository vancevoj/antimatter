package rip.antimatter.start;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import net.minecraft.resources.Identifier;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import rip.antimatter.early.NavGui;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/** Draws the first picture with the game's own graphics device: the panorama, then the rectangles of the title, into a picture of its own of the window's size. */
final class StartPainter implements AutoCloseable {
    private static final int MATRIX = 64, VERTEX = GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, UNIFORM = GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST;
    private final GpuDevice device;
    private final CompiledRenderPipeline flat, room;
    private final GpuBuffer flatMatrix, roomMatrix, fadeMatrix, walls, fadeCorners;
    private GpuBuffer corners;
    private final GpuTexture cube;
    private final GpuTextureView cubeView;
    private GpuTexture sheet;
    private GpuTextureView sheetView;
    private final GpuSampler sharp, smooth;
    private GpuTexture target;
    private GpuTextureView targetView;
    private ByteBuffer scratch = MemoryUtil.memAlloc(64 * 1024);
    private int width, height;
    private int sheetWidth, sheetHeight;

    /** faces: six pictures of the same size, one below the other, in the order of a cube map. */
    StartPainter(GpuDevice device, StartAtlas atlas, ByteBuffer faces, int faceSize) throws Exception {
        this.device = device;
        flat = pipeline("flat", true, new int[][]{{0, 0}, {1, 8}, {2, 16}}, new GpuFormat[]{GpuFormat.RG32_FLOAT, GpuFormat.RG32_FLOAT, GpuFormat.RGBA8_UNORM}, StartQuads.CORNER);
        room = pipeline("room", false, new int[][]{{0, 0}}, new GpuFormat[]{GpuFormat.RGB32_FLOAT}, 12);
        flatMatrix = device.createBuffer(() -> "Antimatter start, flat", UNIFORM, MATRIX);
        roomMatrix = device.createBuffer(() -> "Antimatter start, room", UNIFORM, MATRIX);
        fadeMatrix = device.createBuffer(() -> "Antimatter start, fade", UNIFORM, MATRIX);
        fadeCorners = device.createBuffer(() -> "Antimatter start, fade corners", VERTEX, 6 * StartQuads.CORNER);
        walls = device.createBuffer(() -> "Antimatter start, walls", VERTEX, 36 * 12);
        sharp = device.createSampler(AddressMode.REPEAT, AddressMode.REPEAT, FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.of(0));
        smooth = device.createSampler(AddressMode.REPEAT, AddressMode.REPEAT, FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.of(0));
        cube = device.createTexture("Antimatter start, panorama", READ | GpuTexture.USAGE_CUBEMAP_COMPATIBLE, GpuFormat.RGBA8_UNORM, faceSize, faceSize, 6, 1);
        cubeView = device.createTextureView(cube);
        sheet(atlas);
        CommandEncoder e = device.createCommandEncoder();
        GpuBufferSlice all = e.transientMemory().uploadStaging(faces, 1, GpuBuffer.USAGE_COPY_SRC);
        for (int i = 0; i < 6; i++) e.copyBufferToTexture(all, 0, faceSize * i, faceSize, faceSize * 6, cube, 0, 0, faceSize, faceSize, 0, i);
        ByteBuffer b = scratch(36 * 12);
        // the six walls of a room from -1 to 1, seen from its middle
        int[][] w = {{-1, -1, 1, -1, 1, 1, 1, 1, 1, 1, -1, 1}, {1, -1, 1, 1, 1, 1, 1, 1, -1, 1, -1, -1}, {1, -1, -1, 1, 1, -1, -1, 1, -1, -1, -1, -1},
                {-1, -1, -1, -1, 1, -1, -1, 1, 1, -1, -1, 1}, {-1, -1, -1, -1, -1, 1, 1, -1, 1, 1, -1, -1}, {-1, 1, 1, -1, 1, -1, 1, 1, -1, 1, 1, 1}};
        for (int[] f : w) for (int c : new int[]{0, 1, 2, 2, 3, 0}) b.putFloat(f[c * 3]).putFloat(f[c * 3 + 1]).putFloat(f[c * 3 + 2]);
        e.writeToBuffer(walls.slice(), b.flip());
    }

    private static final int READ = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;

    /** The title's pictures and letters, again when the language has changed. */
    void sheet(StartAtlas atlas) {
        if (sheet != null) {
            sheetView.close();
            sheet.close();
        }
        sheetWidth = atlas.width;
        sheetHeight = atlas.height;
        sheet = device.createTexture("Antimatter start, sheet", READ, GpuFormat.RGBA8_UNORM, sheetWidth, sheetHeight, 1, 1);
        sheetView = device.createTextureView(sheet);
        device.createCommandEncoder().writeToTexture(sheet, atlas.sheet, 0, 0, 0, 0, sheetWidth, sheetHeight);
    }

    private ByteBuffer scratch(int size) {
        if (scratch.capacity() < size) {
            MemoryUtil.memFree(scratch);
            scratch = MemoryUtil.memAlloc(size * 2);
        }
        return scratch.clear().order(ByteOrder.nativeOrder());
    }

    /** The first window has the game's classes for itself (NeoForge, and Fabric next to other mods): without the patch of the compiler. */
    static boolean isolated;

    private CompiledRenderPipeline pipeline(String name, boolean blend, int[][] places, GpuFormat[] formats, int stride) throws Exception {
        var vertices = com.mojang.renderpearl.api.vertex.VertexFormat.builder(0)
            .addAttribute("Position", formats[0]);
        if (places.length == 3) vertices.addAttribute("Spot", formats[1]).addAttribute("Tint", formats[2]);
        var format = vertices.build();
        if (format.getVertexSize() != stride) throw new IllegalStateException("Bad start vertex stride");
        var layout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
            .withUniform("Place", UniformType.UNIFORM_BUFFER)
            .withUniform(name.equals("room") ? "Walls" : "Sheet", UniformType.COMBINED_IMAGE_SAMPLER).build();
        String vertex = name.equals("blur") ? "flat" : name;
        var pipe = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("antimatter", "start_" + name))
            .withVertexShader(Identifier.fromNamespaceAndPath("antimatter", vertex))
            .withFragmentShader(Identifier.fromNamespaceAndPath("antimatter", name))
            .withBindGroupLayout(layout).withCull(false)
            .withColorTargetState(blend ? new ColorTargetState(BlendFunction.TRANSLUCENT) : ColorTargetState.DEFAULT)
            .withVertexBinding(0, format).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).build();
        String vert = source(vertex + ".vert"), frag = source(name + ".frag");
        try (ShaderSource sources = new ShaderSource() {
            public String getShader(Identifier id, ShaderType type) { return type == ShaderType.VERTEX ? vert : frag; }
            public CachedIncludeSource getInclude(Identifier id) { return null; }
            public void close() {}
        }) {
            // The blur pipeline is built on the first menu click, after the title is already visible.
            var slot = isolated ? com.mojang.blaze3d.systems.RenderSystem.class.getDeclaredField("DEVICE") : null;
            if (slot != null) slot.setAccessible(true);
            try {
                if (slot != null) slot.set(null, device);
                var compiled = ScopedValue.where(Start.COMPILING, device).call(() ->
                        device.compilePipeline(pipe, sources, Runnable::run).join().finishCompile());
                if (compiled == null) throw new IllegalStateException("Could not build start pipeline " + name);
                return compiled;
            } finally {
                if (slot != null) slot.set(null, null);
            }
        }
    }

    private static String source(String file) throws java.io.IOException {
        try (InputStream in = StartPainter.class.getResourceAsStream("/antimatter-start/" + file)) {
            if (in == null) throw new java.io.FileNotFoundException(file);
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    /** Draws one picture. spin in degrees, unit: the size of the interface's units in pixels. */
    void draw(int w, int h, float unit, float spin, StartQuads q) {
        CommandEncoder e = device.createCommandEncoder();
        place(e, w, h, unit, spin);
        int size = q.count() * 6 * StartQuads.CORNER;
        corners(size);
        ByteBuffer b = scratch(size);
        q.corners(b, sheetWidth, sheetHeight);
        e.writeToBuffer(corners.slice(0, size), b.flip());
        try (RenderPass p = e.createRenderPass(() -> "Antimatter start", targetView, Optional.of(new Vector4f(0, 0, 0, 1)))) {
            walls(p);
            p.setPipeline(flat);
            p.setUniform("Place", flatMatrix);
            p.setUniform("Sheet", sheetView, sharp);
            p.setVertexBuffer(0, corners.slice());
            p.draw(q.count() * 6, 1, 0, 0);
        }
    }

    /** The picture's size, where rectangles go in it, and where the panorama looks. */
    private void place(CommandEncoder e, int w, int h, float unit, float spin) {
        if (target == null || w != width || h != height) {
            closeTarget();
            width = w;
            height = h;
            target = device.createTexture("Antimatter start, picture", 15, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
            targetView = device.createTextureView(target);
        }
        matrix(e, flatMatrix, new float[]{2 * unit / w, 0, 0, 0, 0, -2 * unit / h, 0, 0, 0, 0, 0, 0, -1, 1, 0.5f, 1});
        matrix(e, roomMatrix, room((float) w / h, spin));
    }

    private void corners(int size) {
        if (corners != null && corners.size() >= size) return;
        if (corners != null) corners.close();
        corners = device.createBuffer(() -> "Antimatter start, corners", VERTEX, size + size / 2);
    }

    private void walls(RenderPass p) {
        p.setPipeline(room);
        p.setUniform("Place", roomMatrix);
        p.setUniform("Walls", cubeView, smooth);
        p.setVertexBuffer(0, walls.slice());
        p.draw(36, 1, 0, 0);
    }

    // ---- the menus behind the title's buttons

    private record Sheet(NavGui.Picture of, GpuTexture texture, GpuTextureView view) {
        void close() {
            view.close();
            texture.close();
        }
    }

    private final Map<String, Sheet> sheets = new HashMap<>();
    private CompiledRenderPipeline blur;
    private GpuSampler edge;
    private GpuBuffer blurCorners;
    private GpuTexture other;
    private GpuTextureView otherView;
    /** As the game blurs behind its menus: three times to the sides and up and down. */
    private static final int PASSES = 6;

    /** Draws a menu: the panorama and what lies in front of it, blurred, then the rectangles of the menu. */
    void menu(int w, int h, NavGui g) throws Exception {
        CommandEncoder e = device.createCommandEncoder();
        place(e, w, h, g.unit(), g.spin());
        for (NavGui.Run r : g.runs()) sheet(e, r.picture(), g.picture(r.picture()));
        int size = g.count() * 6 * NavGui.CORNER;
        corners(size);
        ByteBuffer b = scratch(size);
        g.corners(b);
        e.writeToBuffer(corners.slice(0, size), b.flip());
        if (g.blur() > 0) blur(e, g.blur());
        try (RenderPass p = e.createRenderPass(() -> "Antimatter start, room", targetView, Optional.of(new Vector4f(0, 0, 0, 1)))) {
            walls(p);
            runs(p, g, 0, g.behind());
        }
        if (g.blur() > 0) for (int i = 0; i < PASSES; i++) {
            boolean there = i % 2 == 0;
            try (RenderPass p = e.createRenderPass(() -> "Antimatter start, blur", there ? otherView : targetView, Optional.empty())) {
                p.setPipeline(blur);
                p.setUniform("Place", fadeMatrix);
                p.setUniform("Sheet", there ? targetView : otherView, edge);
                p.setVertexBuffer(0, blurCorners.slice());
                p.draw(6, 1, there ? 0 : 6, 0);
            }
        }
        try (RenderPass p = e.createRenderPass(() -> "Antimatter start, menu", targetView, Optional.empty())) {
            runs(p, g, g.behind(), g.runs().size());
        }
    }

    private void runs(RenderPass p, NavGui g, int from, int to) {
        p.setPipeline(flat);
        p.setUniform("Place", flatMatrix);
        p.setVertexBuffer(0, corners.slice());
        for (NavGui.Run r : g.runs().subList(from, to)) {
            int[] c = r.cut();
            if (c != null && (c[2] <= c[0] || c[3] <= c[1])) continue;
            if (c == null) p.disableScissor();
            else p.enableScissor(c[0], height - c[3], c[2] - c[0], c[3] - c[1]);
            Sheet s = sheets.get(r.picture());
            p.setUniform("Sheet", s.view, s.of.smooth() ? smooth : sharp);
            p.draw(r.count() * 6, 1, r.first() * 6, 0);
        }
    }

    private void sheet(CommandEncoder e, String name, NavGui.Picture i) {
        Sheet had = sheets.get(name);
        if (had != null && had.of == i) return;
        if (had != null) had.close();
        GpuTexture t = device.createTexture("Antimatter start, " + name, READ, GpuFormat.RGBA8_UNORM, i.width(), i.height(), 1, 1);
        ByteBuffer px = MemoryUtil.memAlloc(i.rgba().length).put(i.rgba()).flip();
        try {
            e.writeToTexture(t, px, 0, 0, 0, 0, i.width(), i.height());
        } finally {
            MemoryUtil.memFree(px);
        }
        sheets.put(name, new Sheet(i, t, device.createTextureView(t)));
    }

    private void blur(CommandEncoder e, int radius) throws Exception {
        if (blur == null) {
            blur = pipeline("blur", false, new int[][]{{0, 0}, {1, 8}, {2, 16}}, new GpuFormat[]{GpuFormat.RG32_FLOAT, GpuFormat.RG32_FLOAT, GpuFormat.RGBA8_UNORM}, StartQuads.CORNER);
            edge = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.of(0));
            blurCorners = device.createBuffer(() -> "Antimatter start, blur corners", VERTEX, 12 * StartQuads.CORNER);
        }
        if (other == null) {
            other = device.createTexture("Antimatter start, other picture", 15, GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            otherView = device.createTextureView(other);
        }
        whole(e);
        ByteBuffer b = scratch(12 * StartQuads.CORNER);
        square(b, 255, 0, radius, 255);
        square(b, 0, 255, radius, 255);
        e.writeToBuffer(blurCorners.slice(), b.flip());
    }

    /** Places from 0 to 1 cover the picture. */
    private void whole(CommandEncoder e) {
        matrix(e, fadeMatrix, new float[]{2, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, -1, -1, 0.5f, 1});
    }

    private static void square(ByteBuffer to, int red, int green, int blue, int alpha) {
        for (int c : new int[]{0, 1, 2, 2, 3, 0}) {
            float x = c == 0 || c == 1 ? 0 : 1, y = c == 0 || c == 3 ? 0 : 1;
            to.putFloat(x).putFloat(y).putFloat(x).putFloat(y).put((byte) red).put((byte) green).put((byte) blue).put((byte) alpha);
        }
    }

    GpuTextureView picture() {
        return targetView;
    }

    /** Lays the last picture over another one, share 1: nothing of the other one is left. */
    void over(GpuTextureView other, float share) {
        if (targetView == null) return;
        CommandEncoder e = device.createCommandEncoder();
        whole(e);
        ByteBuffer b = scratch(6 * StartQuads.CORNER);
        square(b, 255, 255, 255, Math.clamp(Math.round(share * 255), 0, 255));
        e.writeToBuffer(fadeCorners.slice(), b.flip());
        try (RenderPass p = e.createRenderPass(() -> "Antimatter start, fade", other, Optional.empty())) {
            p.setPipeline(flat);
            p.setUniform("Place", fadeMatrix);
            p.setUniform("Sheet", targetView, sharp);
            p.setVertexBuffer(0, fadeCorners.slice());
            p.draw(6, 1, 0, 0);
        }
    }

    private void matrix(CommandEncoder e, GpuBuffer to, float[] m) {
        ByteBuffer b = scratch(MATRIX);
        for (float f : m) b.putFloat(f);
        e.writeToBuffer(to.slice(), b.flip());
    }

    /** The view from the middle of the room as the game has it: 85 degrees high, ten degrees down, turned by spin. Column by column. */
    private static float[] room(float aspect, float spin) {
        double f = 1 / Math.tan(Math.toRadians(85) / 2), s = Math.toRadians(spin), t = Math.PI + Math.toRadians(10);
        double cs = Math.cos(s), sn = Math.sin(s), ct = Math.cos(t), st = Math.sin(t);
        // rows of the turn: x' = cs x + sn z; then about the x axis by t: y' = ct y - st z'', z' = st y + ct z'', with z'' = -sn x + cs z
        double[] x = {cs, 0, sn}, y = {st * sn, ct, -st * cs}, z = {-ct * sn, st, ct * cs};
        float[] m = new float[16];
        for (int c = 0; c < 3; c++) {
            m[c * 4] = (float) (x[c] * f / aspect);
            m[c * 4 + 1] = (float) (y[c] * f);
            m[c * 4 + 2] = (float) (-z[c] * 0.5);
            m[c * 4 + 3] = (float) -z[c];
        }
        return m;
    }

    private void closeTarget() {
        if (targetView != null) targetView.close();
        if (target != null) target.close();
        targetView = null;
        target = null;
        if (otherView != null) otherView.close();
        if (other != null) other.close();
        otherView = null;
        other = null;
    }

    @Override
    public void close() {
        closeTarget();
        sheetView.close();
        sheet.close();
        cubeView.close();
        cube.close();
        for (GpuBuffer b : new GpuBuffer[]{flatMatrix, roomMatrix, fadeMatrix, walls, fadeCorners, corners, blurCorners}) if (b != null) b.close();
        sheets.values().forEach(Sheet::close);
        flat.close();
        room.close();
        if (blur != null) blur.close();
        if (edge != null) edge.close();
        sharp.close();
        smooth.close();
        MemoryUtil.memFree(scratch);
    }
}
