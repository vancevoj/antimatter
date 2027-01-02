package rip.antimatter.land;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import rip.antimatter.shading.Shaders;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.chunk.RenderChunk;
import net.minecraft.potion.Potion;
import net.minecraft.util.BlockPos;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GLContext;

import java.nio.ByteBuffer;
import java.util.*;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;

/** A separate depth range for distant terrain. Raw GL state is bracketed after flushing the client batcher. */
final class LandDraw implements LandView.Pieces, LandFocus.Pieces {
    static int surface, ambient;
    /** The game's table of light. */
    static int[] table;
    private static final String PLANT = "uniform vec4 am_plant[24];\n"
            + "vec2 sprout(inout vec3 pos, int sprite) {\n"
            + "    float packedSide = floor(gl_MultiTexCoord0.w / 256.0);\n"
            + "    float corner = mod(packedSide, 4.0);\n"
            + "    float right = step(2.0, corner);\n"
            + "    float bottom = step(1.0, abs(corner - 1.5));\n"
            + "    float shift = mod(floor(gl_MultiTexCoord0.x / 256.0), 256.0);\n"
            + "    vec2 offsetXZ = vec2(floor(packedSide / 8.0), floor(shift / 16.0)) / 15.0 - 0.5;\n"
            + "    if (sprite < 2) pos.y += (mod(shift, 16.0) / 15.0 - 1.0) * 0.2;\n"
            + "    float across = mix(-0.45, 0.45, right);\n"
            + "    pos.xz += 0.5 + offsetXZ * 0.5 + vec2(across, mod(packedSide, 8.0) < 4.0 ? across : -across);\n"
            + "    vec4 tile = am_plant[sprite];\n"
            + "    return mix(tile.xy, tile.zw, vec2(right, bottom));\n"
            + "}\n";

    private static String vertex() {
        String depth = GLContext.getCapabilities().GL_NV_fog_distance ? "length(view.xyz)" : "abs(view.z)";
        return "#version 120\n" + PLANT
                + "uniform vec4 anchor; uniform vec3 tone, unlit; varying float shoreline; uniform float reach; uniform bool blendFog; uniform vec2 fogAt;\n"
                + "varying vec4 paint; varying vec3 field; varying float haze;\n"
                + "void main(){vec3 pos = gl_Vertex.xyz + anchor.xyz;\n"
                + "int kind=int(mod(gl_MultiTexCoord0.w,256.0)); field=vec3(0.0);\n"
                + "if(kind>=16){field.xy=sprout(pos,kind-16);field.z=length(pos)+.001;}\n"
                + "if(kind==12){pos.y-=1.0/9.0+.001;field=vec3(gl_Vertex.xz,-1.0);} vec4 view = gl_ModelViewMatrix*vec4(pos,1.0);\n"
                + "vec4 p = gl_ProjectionMatrix*view; float f = reach*1.5+512.0;\n"
                + "if(abs(anchor.w)<1.0){if(anchor.w>0.0){float drop=mod(floor(gl_MultiTexCoord0.w/2048.0),16.0);\n"
                + "p=gl_ProjectionMatrix*(view-gl_ModelViewMatrix[1]*(drop+0.25));}\n"
                + "gl_Position=p;field=vec3(0.0);paint=vec4(1.0);haze=0.0;shoreline=1.0;return;}\n"
                + "shoreline=anchor.w<0.0?p.w-gl_ProjectionMatrix[3].z/(gl_ProjectionMatrix[2].z+1.0)+.025:1.0;\n"
                + "p.z=((f+1.0)*p.w-2.0*f)/(f-1.0); gl_Position=p;\n"
                + "float lamp=mod(gl_MultiTexCoord0.x,16.0)/15.0; float sky=mod(floor(gl_MultiTexCoord0.x/16.0),16.0)/15.0;\n"
                + "vec3 sun=max(mix(unlit,tone,sky/(4.0-3.0*sky)),vec3(1.0,.78,.51)*lamp);\n"
                + "float d=length(pos.xz)/reach; float depth=" + depth + "/reach;\n"
                + "haze=blendFog?clamp((depth-fogAt.x)/(fogAt.y-fogAt.x),0.0,1.0):smoothstep(.85,1.0,d);\n"
                + "paint=vec4(gl_Color.rgb*sun,gl_Color.a*(1.0-smoothstep(.91,1.0,d)));}\n";
    }

    private static final String FRAGMENT = "#version 120\n"
            + "#ifdef GL_ARB_shader_texture_lod\n"
            + "#extension GL_ARB_shader_texture_lod : enable\n"
            + "#endif\n"
            + "uniform sampler2D gtexture; varying vec4 paint; varying vec3 field; varying float haze,shoreline;\n"
            + "uniform vec4 stillTile, stillMean;\n"
            + "vec4 lake(vec2 pos) {\n"
            + "    vec2 span = stillTile.zw - stillTile.xy;\n"
            + "    vec2 uv = stillTile.xy + fract(pos) * span;\n"
            + "    vec2 dx = dFdx(pos), dy = dFdy(pos);\n"
            + "    float fade = smoothstep(0.65, 1.5, max(length(dx), length(dy)));\n"
            + "    if (fade >= 1.0 || span.x <= 0.0) return vec4(1.0);\n"
            + "#ifdef GL_ARB_shader_texture_lod\n"
            + "    vec4 now = texture2DGradARB(gtexture, uv, span * dx, span * dy);\n"
            + "#else\n"
            + "    vec4 now = texture2D(gtexture, uv, -10.0);\n"
            + "#endif\n"
            + "    return mix(now / max(stillMean, vec4(0.0039)), vec4(1.0), fade);\n"
            + "}\n"
            + "void main(){if(paint.a<.003||shoreline<0.0)discard;vec3 color=paint.rgb;\n"
            + "if(field.z>0.0){vec4 texel=texture2D(gtexture,field.xy,-12.0*(1.0-smoothstep(135.0,240.0,field.z)));\n"
            + "float cut=.34-.16*smoothstep(60.0,160.0,field.z)+smoothstep(220.0,340.0,field.z);\n"
            + "if(texel.a<cut)discard;color*=texel.rgb;}\n"
            + "float alpha=paint.a; if(field.z<0.0){vec4 w=lake(field.xy);color*=w.rgb;alpha*=w.a;}\n"
            + "gl_FragColor=vec4(mix(color,gl_Fog.color.rgb,haze),alpha);}\n";

    private final LandAtlas atlas = new LandAtlas();
    private static final int STRIDE = LandVertices.BYTES;
    private int program, anchor, tone, unlit, reach, blendFog, fogAt, maskRange;
    private final java.nio.FloatBuffer projection = BufferUtils.createFloatBuffer(16);
    private final LandClip clip = new LandClip();
    private final List<Piece> order = new ArrayList<>(), shown = new ArrayList<>();
    private long[] ordered;
    private final java.util.function.IntBinaryOperator cast = this::cast;
    private double shadowX, shadowY, shadowZ;
    private int realRadius, revision, casters;
    private final Map<Long, Piece> pieces = new HashMap<>();
    private final long[] covered = new long[128 * 128];
    private final long[] stamp = new long[128 * 128];
    private final int[] wetSections = new int[128 * 128];
    private final long[] wetFrame = new long[128 * 128];
    private long frame, choice, bytes;
    private final java.nio.FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private ByteBuffer transfer;
    int drawn;

    private static final class Layer {
        final int buffer, size, bottom, top;
        final int[] offsets, edges;
        final int[] levels;
        Layer(int buffer, LandVertices.Part part, boolean water) {
            this.buffer = buffer;
            this.bottom = part.bottom;
            this.top = part.top;
            this.offsets = part.starts();
            this.edges = part.edges();
            this.size = part.count() * STRIDE;
            // A translucent section can be ready before the seafloor beneath it.
            // Record the sections containing water tops, once per upload.
            levels = water && offsets.length > 2 ? new int[offsets.length - 1] : null;
            if (levels != null) {
                ByteBuffer data = part.data();
                for (int i = 0; i < levels.length; i++) {
                    for (int k = offsets[i]; k < offsets[i + 1]; k += 4) {
                        int y = data.getShort(k * STRIDE + 2) - 2049;
                        levels[i] |= 1 << (y >> 4);
                    }
                }
            }
        }
    }

    private static final class Piece {
        final long key;
        final int side, x, z, width, bottom, top;
        final Layer land, water;
        long used;
        Piece(long key, Layer land, Layer water, long used) {
            this.key = key;
            width = LandKey.width(LandKey.level(key));
            side = LandVertices.chunks(LandKey.level(key));
            this.x = LandKey.x(key) * width;
            this.z = LandKey.z(key) * width;
            this.land = land;
            bottom = Math.min(land == null ? Integer.MAX_VALUE : land.bottom, water == null ? Integer.MAX_VALUE : water.bottom);
            top = Math.max(land == null ? Integer.MIN_VALUE : land.top, water == null ? Integer.MIN_VALUE : water.top);
            this.water = water;
            this.used = used;
        }
    }

    @Override public boolean ready(long key) { return pieces.containsKey(key); }

    @Override public int low(long key) {
        Piece p = pieces.get(key);
        return p == null || p.bottom > p.top ? 0 : p.bottom;
    }

    @Override public int high(long key) {
        Piece p = pieces.get(key);
        return p == null || p.bottom > p.top ? 0 : p.top;
    }

    // ---- real chunks far away

    /** Null: nowhere, this is somebody else's world. */
    LandFocus focus;
    private final LandLens lens = new LandLens();
    /** The ones in view, and whether what draws now can draw them. */
    private final List<LandFocus.Near> close = new ArrayList<>();
    private boolean closely;
    private float fogStart = .16F, fogEnd = 1;
    private java.nio.IntBuffer words;

    @Override public int[] heights(long key) {
        Piece p = pieces.get(key);
        return p == null || p.bottom > p.top ? null : new int[]{p.bottom, p.top};
    }

    @Override public int upload(int[] data, int count) {
        if (Feature.GL.on()) GL.sync();
        if (words == null || words.capacity() < count) words = BufferUtils.createIntBuffer(Integer.highestOneBit(count) * 2);
        words.clear();
        words.put(data, 0, count).flip();
        int before = glGetInteger(GL_ARRAY_BUFFER_BINDING), buffer = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, words, GL_STATIC_DRAW);
        glBindBuffer(GL_ARRAY_BUFFER, before);
        return buffer;
    }

    @Override public void free(int buffer) {
        glDeleteBuffers(buffer);
    }

    /** The turn of the eye and its projection as they are now. */
    LandScope scope(double height, double fov, int most, LandScope before) {
        glGetFloat(GL_PROJECTION_MATRIX, projection);
        if (projection.get(5) <= LandScope.usual(projection.get(5), fov) * 1.001) return null;
        glGetFloat(GL_MODELVIEW_MATRIX, matrix);
        LandScope s = new LandScope(matrix, projection, height / 2 * projection.get(5), most);
        if (before == null) return s;
        if (s.still(before)) return before;
        s.columns = Math.max(LandScope.SHARP, before.columns / 1.2);
        return s;
    }

    private void close(Minecraft mc, boolean wet, double x, double y, double z, int range, int pack) {
        if (!closely || close.isEmpty()) return;
        if (pack >= 0) glUniform4f(glGetUniformLocation(glGetInteger(GL_CURRENT_PROGRAM), "am_farOrigin"), 0, 0, 0, 0);
        drawn += lens.draw(mc, atlas, close, wet ? 1 : 0, x, y, z, range, pack, table, Feature.DH_BLEND.on(), fogStart, fogEnd);
    }

    private static int shader(String source, int type) {
        int s = glCreateShader(type);
        glShaderSource(s, source);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == GL_FALSE) {
            String problem = glGetShaderInfoLog(s, 1024);
            glDeleteShader(s);
            throw new IllegalStateException(problem);
        }
        return s;
    }

    static int link(String vertex, String fragment) {
        int program = glCreateProgram();
        for (int type : new int[]{GL_VERTEX_SHADER, GL_FRAGMENT_SHADER}) {
            int s = shader(type == GL_VERTEX_SHADER ? vertex : fragment, type);
            glAttachShader(program, s);
            glDeleteShader(s);
        }
        glLinkProgram(program);
        if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) throw new IllegalStateException(glGetProgramInfoLog(program, 1024));
        return program;
    }

    private void start() {
        if (!GLContext.getCapabilities().OpenGL20) throw new IllegalStateException("Distant Land needs OpenGL 2");
        program = link(vertex(), FRAGMENT);
        anchor = glGetUniformLocation(program, "anchor");
        tone = glGetUniformLocation(program, "tone");
        unlit = glGetUniformLocation(program, "unlit");
        reach = glGetUniformLocation(program, "reach");
        blendFog = glGetUniformLocation(program, "blendFog");
        fogAt = glGetUniformLocation(program, "fogAt");
    }

    private Layer upload(LandVertices.Part p, boolean water) {
        if (p.count() == 0) return null;
        int n = p.count() * STRIDE;
        if (transfer == null || transfer.capacity() < n) transfer = BufferUtils.createByteBuffer(Integer.highestOneBit(n) * 2);
        transfer.clear();
        transfer.put(p.data());
        transfer.flip();
        int buffer = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferData(GL_ARRAY_BUFFER, transfer, GL_STATIC_DRAW);
        bytes += n;
        return new Layer(buffer, p, water);
    }

    void place(Land.Made made) {
        if (Feature.GL.on()) GL.sync();
        int before = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            Piece next = new Piece(made.key, upload(made.vertices.solid(), false), upload(made.vertices.water(), true), choice);
            ordered = null;
            drop(pieces.put(made.key, next));
        } finally { glBindBuffer(GL_ARRAY_BUFFER, before); }
    }

    private void drop(Piece piece) {
        if (piece == null) return;
        if (piece.land != null) { glDeleteBuffers(piece.land.buffer); bytes -= piece.land.size; }
        if (piece.water != null) { glDeleteBuffers(piece.water.buffer); bytes -= piece.water.size; }
    }

    void keep(long[] view, int wanted) {
        choice++;
        ordered = null;
        for (long key : view) {
            Piece piece = pieces.get(key);
            if (piece != null) piece.used = choice;
        }
        if (pieces.size() < Math.max(768, wanted * 2) && bytes < (256L << 20)) return;
        Iterator<Piece> iter = pieces.values().iterator();
        while (iter.hasNext()) {
            Piece p = iter.next();
            if (choice - p.used > 18) { drop(p); iter.remove(); }
        }
    }

    private static int at(int x, int z) { return (x & 127) << 7 | z & 127; }
    private static long key(int x, int z) { return (long) x << 32 | z & 0xffffffffL; }

    private boolean real(int x, int z) {
        int i = at(x, z);
        return stamp[i] == frame && covered[i] == key(x, z) || closely && focus.chunk(x, z);
    }

    // In a section crossing the far plane, let the shader trim just the covered pixels.
    private int waterCover(int x, int z, int levels) {
        int i = at(x, z);
        if (wetFrame[i] != frame) return 0;
        int sections = wetSections[i];
        if ((sections & levels) == levels) return 1;
        return ((sections | sections >>> 16) & levels) == levels ? 2 : 0;
    }

    // Real terrain replaces the background only in the part of the view it can
    // cover. A single visible section does not mean the ground below it passed
    // the far plane. Keep one full chunk underneath the moving edge as well.
    private void mask(RenderGlobal renderer, double xEye, double yEye, double zEye, int chunks,
                      float nx, float ny, float nz, float shift) {
        frame++;
        maskRange = (chunks + 1) * 16;
        double radius = Math.max(0, (chunks - 1) * 16);
        double depth = Math.max(yEye * ny, (yEye - 256) * ny) - shift;
        double limit = Math.min(radius, (chunks * 16 * 1.4) - depth - 2);
        // With a file pack both layers use the extended projection. A real
        // water section that crosses the old clip plane still draws in full.
        double far = Shaders.sharedDepth() ? Double.POSITIVE_INFINITY : projection.get(14) / (projection.get(10) + 1.0);
        double extent = (Math.abs(nx) + Math.abs(ny) + Math.abs(nz)) * 8.0;
        for (int i = 0; i < renderer.renderInfos.size(); i++) {
            RenderChunk c = renderer.renderInfos.get(i).renderChunk;
            BlockPos p = c.getPosition();
            int x = p.getX() >> 4, z = p.getZ() >> 4, at = at(x, z);
            // A queued rebuild still draws the previously published translucent mesh.
            // Test it before the column shortcut. The bed and surface can occupy
            // different sections, and either one can become drawable first.
            if (!c.compiledChunk.isLayerEmpty(net.minecraft.util.EnumWorldBlockLayer.TRANSLUCENT)) {
                int y = p.getY();
                double center = (xEye - x * 16 - 8) * nx + (yEye - y - 8) * ny
                        + (zEye - z * 16 - 8) * nz - shift;
                // Real water must cover the whole section before retiring its surface.
                // Keep the distant bed underneath it until the opaque pass can cover it.
                if (center - extent < far) {
                    if (wetFrame[at] != frame) {
                        wetFrame[at] = frame;
                        wetSections[at] = 0;
                    }
                    int bit = 1 << (y >> 4);
                    wetSections[at] |= center + extent < far - .5 ? bit : bit << 16;
                }
            }
            if (c.needsUpdate || stamp[at] == frame && covered[at] == key(x, z)) continue;
            if (limit <= 0 || c.compiledChunk.isLayerEmpty(net.minecraft.util.EnumWorldBlockLayer.SOLID)) continue;
            double dx = Math.abs((x * 16 + 8) - xEye) + 8;
            double dz = Math.abs((z * 16 + 8) - zEye) + 8;
            if (dx * dx + dz * dz > radius * radius || dx * Math.abs(nx) + dz * Math.abs(nz) >= limit) continue;
            covered[at] = key(x, z);
            stamp[at] = frame;
        }
    }

    private static void part(int a, int b) {
        if (a < b) glDrawArrays(GL_QUADS, a, b - a);
    }

    /** Extend the light's depth map past the real view. Include off-camera casters,
     * skip water, seam skirts and coarse tiles, and never cast over a real chunk. */
    private int cast(int origin, int reach) {
        casters = 0;
        if (origin < 0 || realRadius * 16 > reach + 64) return 0;
        int cx = (int) Math.floor(shadowX) >> 4, cz = (int) Math.floor(shadowZ) >> 4;
        int before = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            glEnableClientState(GL_VERTEX_ARRAY);
            for (int i = 0; i < order.size(); i++) {
                Piece p = order.get(i);
                Layer land = p.land;
                if (land == null || p.side == 1) continue;
                double dx = p.x - shadowX, dz = p.z - shadowZ;
                if (dx > reach + 48 || dx + p.width < -reach - 48 || dz > reach + 8 || dz + p.width < -reach - 8) continue;
                int cells = p.side * p.side, start = -1;
                boolean bound = false;
                for (int k = 0; k < cells; k++) {
                    int x = (p.x >> 4) + k % p.side, z = (p.z >> 4) + k / p.side;
                    if (Math.abs(cx - x) <= realRadius && Math.abs(cz - z) <= realRadius) {
                        if (start >= 0) { part(start, land.offsets[k]); start = -1; }
                        continue;
                    }
                    if (land.offsets[k] == land.offsets[k + 1]) continue;
                    if (!bound) {
                        bound = true;
                        casters++;
                        glUniform4f(origin, (float) dx, (float) -shadowY - 2048, (float) dz, 1);
                        glBindBuffer(GL_ARRAY_BUFFER, land.buffer);
                        glVertexPointer(3, GL_SHORT, STRIDE, 0L);
                    }
                    if (start < 0) start = land.offsets[k];
                }
                if (start >= 0) part(start, land.offsets[cells]);
            }
        } finally {
            glUniform4f(origin, 0, 0, 0, 0);
            glPopClientAttrib();
            glBindBuffer(GL_ARRAY_BUFFER, before);
        }
        return casters;
    }

    private void origin(int location, double dx, double dy, double dz, float range) {
        glUniform4f(location >= 0 ? location : anchor, (float) dx, (float) dy - 2048, (float) dz, range);
    }

    private boolean show(Piece p, Layer l, double x, double y, double z, int origin, int range) {
        int n = p.side, cells = n * n;
        int cx = p.x >> 4, cz = p.z >> 4;
        double dx = p.x - x, dz = p.z - z;
        origin(origin, dx, -y, dz, range);
        glBindBuffer(GL_ARRAY_BUFFER, l.buffer);
        glVertexPointer(3, GL_SHORT, STRIDE, 0L);
        glColorPointer(4, GL_UNSIGNED_BYTE, STRIDE, 8L);
        glTexCoordPointer(4, GL_SHORT, STRIDE, 6L);
        // Coarse parent tiles have no chunk cuts. They remain a backdrop until all children are ready.
        // Beyond the replacement mask even the adjacent chunk cannot need a skirt.
        if (n == 1 || !closely && (dx > maskRange || dz > maskRange || dx + p.width < -maskRange || dz + p.width < -maskRange)) {
            part(0, l.offsets[cells]);
            return true;
        }
        // A ray through the last real column may hit the floor several columns
        // farther away. Keep the submerged background under the transition.
        Layer surface = (origin < 0 || Shaders.sharedDepth()) && l == p.land ? p.water : null;
        boolean any = false, trim = false;
        int start = -1;
        for (int i = 0; i < cells; i++) {
            int sx = cx + i % n, sz = cz + i / n;
            int cover = l.levels != null ? waterCover(sx, sz, l.levels[i]) : 0;
            boolean bed = surface != null && surface.levels != null && surface.levels[i] != 0;
            if (l.levels == null ? !bed && real(sx, sz) : cover == 1) {
                if (start >= 0) { part(start, l.offsets[i]); start = -1; }
                continue;
            }
            if (trim != (cover == 2)) {
                if (start >= 0) { part(start, l.offsets[i]); start = -1; }
                trim = cover == 2;
                origin(origin, dx, -y, dz, trim ? -range : range);
            }
            if (l.offsets[i] < l.offsets[i + 1]) any = true;
            if (start == -1) start = l.offsets[i];
            if (l.edges != null) for (int side = 0; side < 4; side++) {
                int j = side * cells + i;
                if (l.edges[j] == l.edges[j + 1]) continue;
                if (real(sx + (side == 2 ? -1 : side == 3 ? 1 : 0), sz + (side == 0 ? -1 : side == 1 ? 1 : 0)))
                    part(l.edges[j], l.edges[j + 1]);
            }
        }
        if (start >= 0) part(start, l.offsets[cells]);
        return any;
    }

    // The sea floor may arrive a frame before the water above it. Keep the
    // depth of the missing tops in the game's projection so that a real floor
    // cannot paint over a lake already drawn in the distant projection.
    private void holdWater(double x, double y, double z) {
        boolean active = false;
        for (Piece p : shown) {
            Layer l = p.water;
            if (l == null || l.levels == null) continue;
            double dx = p.x - x, dz = p.z - z;
            if (dx > maskRange || dz > maskRange || dx + p.width < -maskRange || dz + p.width < -maskRange) continue;
            if (!active) {
                glColorMask(false, false, false, false);
                glUseProgram(program);
                active = true;
            }
            glBindBuffer(GL_ARRAY_BUFFER, l.buffer);
            glVertexPointer(3, GL_SHORT, STRIDE, 0L);
            glColorPointer(4, GL_UNSIGNED_BYTE, STRIDE, 8L);
            glTexCoordPointer(4, GL_SHORT, STRIDE, 6L);

            // A ray through real water can reach the bed in the next chunk.
            // Keep the floor behind both kinds of surface. This hides exposed
            // walls below the bed without covering the real floor itself.
            int n = p.side, cells = n*n, start = -1;
            origin(-1, dx, -y, dz, .5f);
            part(0, l.offsets[cells]);
            origin(-1, dx, -y, dz, 0);
            for (int i = 0; i < cells; i++) {
                int cx = (p.x >> 4) + i % n, cz = (p.z >> 4) + i / n;
                if (l.levels[i] != 0 && waterCover(cx, cz, l.levels[i]) == 0) {
                    if (start < 0) start = l.offsets[i];
                } else if (start >= 0) {
                    part(start, l.offsets[i]);
                    start = -1;
                }
            }
            if (start >= 0) part(start, l.offsets[cells]);
        }
    }

    // A file pack needs all opaque geometry before its depth copy and deferred
    // passes. Submit the outer water just before the game's translucent layer.
    private void water(Minecraft mc, double x, double y, double z, int distance) {
        if (Feature.GL.on()) GL.sync();
        int before = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int origin = Shaders.distant(true);
        if (origin < 0) return;
        glPushAttrib(GL_ENABLE_BIT | GL_DEPTH_BUFFER_BIT | GL_CURRENT_BIT);
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glDepthMask(true);
            glDisable(GL_CULL_FACE);
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
            glEnableClientState(GL_VERTEX_ARRAY);
            glEnableClientState(GL_COLOR_ARRAY);
            glEnableClientState(GL_TEXTURE_COORD_ARRAY);
            atlas.bindLake(mc, glGetInteger(GL_CURRENT_PROGRAM));
            int pack = close.isEmpty() ? -1 : LandLens.pack();
            closely = pack >= 0;
            for (int i = shown.size() - 1; i >= 0; i--) {
                Piece p = shown.get(i);
                if (p.water != null && !(closely && focus.of(p.key) != null) && show(p, p.water, x, y, z, origin, distance)) drawn++;
            }
            close(mc, true, x, y, z, distance, pack);
        } finally {
            atlas.release();
            glBindBuffer(GL_ARRAY_BUFFER, before);
            glPopClientAttrib();
            glPopAttrib();
            Shaders.endTerrain();
        }
    }

    void draw(Minecraft mc, long[] visible, double x, double y, double z, float partial, int distance, int dimension, boolean twice) {
        drawn = 0;
        if (dimension != 1 && net.minecraft.entity.boss.BossStatus.statusBarTime > 0 && net.minecraft.entity.boss.BossStatus.hasColorModifier) return;
        if (mc.thePlayer.isInsideOfMaterial(Material.water) || mc.thePlayer.isInsideOfMaterial(Material.lava)
                || mc.thePlayer.isPotionActive(Potion.blindness)) return;
        if (Feature.GL.on()) GL.sync();
        int previous = glGetInteger(GL_CURRENT_PROGRAM);
        if (previous != 0) return;
        if (program == 0) start();
        int before = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        glGetFloat(GL_MODELVIEW_MATRIX, matrix);
        float nx = matrix.get(2), ny = matrix.get(6), nz = matrix.get(10), shift = matrix.get(14);
        glGetFloat(GL_PROJECTION_MATRIX, projection);
        clip.set(matrix, projection);
        if (visible != ordered) {
            order.clear();
            for (long key : visible) {
                Piece p = pieces.get(key);
                if (p != null && p.bottom <= p.top) order.add(p);
            }
            ordered = visible;
            revision++;
        }
        shown.clear();
        close.clear();
        closely = false;
        boolean anyWater = false;
        for (int i = 0; i < order.size(); i++) {
            Piece p = order.get(i);
            if (clip.visible(p.x - x, p.z - z, p.width, p.bottom - y, p.top - y)) {
                shown.add(p);
                anyWater |= p.water != null;
                LandFocus.Near n = focus == null || p.side != 2 ? null : focus.of(p.key);
                if (n != null) {
                    close.add(n);
                    anyWater |= n.corners[1] > 0;
                }
            }
        }
        if (shown.isEmpty()) return;
        mask(mc.renderGlobal, x, y, z, mc.gameSettings.renderDistanceChunks, nx, ny, nz, shift);
        if (dimension == 0 && Shaders.active()) {
            shadowX = x;
            shadowY = y;
            shadowZ = z;
            realRadius = mc.gameSettings.renderDistanceChunks;
            Shaders.distantShadows(cast, revision);
        }
        glPushAttrib(GL_ENABLE_BIT | GL_DEPTH_BUFFER_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT);
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            glUseProgram(program);
            glUniform1i(blendFog, Feature.DH_BLEND.on() ? 1 : 0);
            int thick = rip.antimatter.early.GameOptions.integer("land.fog", 100, 0, 200);
            fogStart = LandWish.fogStart(.16F, thick);
            fogEnd = LandWish.fogEnd(thick);
            glUniform2f(fogAt, fogStart, fogEnd);
            glUniform1f(reach, dimension == -1 ? Math.min(distance, 280) : distance);
            float day = dimension == 0 ? mc.theWorld.getSunBrightness(partial) : dimension == 1 ? .72f : .58f;
            float light = dimension == -1 ? .38F : .19f + .81f * day;
            int color = dimension == 0 ? surface : ambient;
            if (color != 0 && Feature.DH_LIGHTING.on()) {
                float r = ((color >>> 16) & 255) / 255f, g = ((color >>> 8) & 255) / 255f, b = (color & 255) / 255f;
                glUniform3f(tone, r, g, b);
            } else glUniform3f(tone, light, light, light);
            // Water floors have reduced skylight. The surface itself stays sunlit.
            int shade = Feature.DH_LIGHTING.on() ? ambient : 0;
            if (shade != 0) glUniform3f(unlit, (shade >> 16 & 255) / 255f, (shade >> 8 & 255) / 255f, (shade & 255) / 255f);
            else glUniform3f(unlit, .04f, .04f, .04f);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_LIGHTING);
            glDisable(GL_CULL_FACE);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
            glEnableClientState(GL_VERTEX_ARRAY);
            glEnableClientState(GL_COLOR_ARRAY);
            glEnableClientState(GL_TEXTURE_COORD_ARRAY);
            glUseProgram(previous);
            boolean shared = Shaders.sharedDepth();
            for (int stage = 0; stage < 2; stage++) {
                boolean wet = stage == 1;
                if (wet && !anyWater) break;
                if (wet && shared) {
                    Shaders.water(() -> water(mc, x, y, z, distance));
                    break;
                }
                glDepthMask(!wet);
                int origin = Shaders.distant(wet);
                if (origin < 0) glUseProgram(program);
                try {
                    int active = origin < 0 ? program : glGetInteger(GL_CURRENT_PROGRAM);
                    if (wet) atlas.bindLake(mc, active);
                    else atlas.bind(mc, active);
                    int pack = origin < 0 || close.isEmpty() ? -1 : LandLens.pack();
                    closely = !close.isEmpty() && (origin < 0 || pack >= 0);
                    // Now and then all of it is drawn a second time in the same place: so the land knows what it costs here (LandCost).
                    for (int again = twice && !wet ? 2 : 1; again > 0; again--) for (int i = 0, n = shown.size(); i < n; i++) {
                        Piece piece = shown.get(wet ? n - 1 - i : i);
                        Layer layer = wet ? piece.water : piece.land;
                        if (closely && focus.of(piece.key) != null) continue;
                        if (layer != null && show(piece, layer, x, y, z, origin, distance)) drawn++;
                    }
                    if (origin < 0) atlas.release();
                    close(mc, wet, x, y, z, dimension == -1 ? Math.min(distance, 280) : distance, pack);
                } finally {
                    atlas.release();
                    if (origin >= 0) Shaders.endTerrain();
                    else glUseProgram(previous);
                }
            }
            // In a shared projection real terrain can keep and test this depth.
            if (shared) return;
            // Real terrain starts with the depth it would have after the sky.
            glDepthMask(true);
            if (drawn > 0) {
                glClear(GL_DEPTH_BUFFER_BIT);
                if (anyWater && !Shaders.active()) holdWater(x, y, z);
            }
        } finally {
            glBindBuffer(GL_ARRAY_BUFFER, before);
            glPopClientAttrib();
            glUseProgram(previous);
            glPopAttrib();
        }
    }

    void close() {
        for (Piece p : pieces.values()) drop(p);
        pieces.clear();
        if (focus != null) focus.close(this);
        lens.close();
        order.clear();
        shown.clear();
        close.clear();
        ordered = null;
        if (program != 0) glDeleteProgram(program);
        program = 0;
        transfer = null;
    }
}
