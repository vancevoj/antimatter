package rip.antimatter.modern;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import rip.antimatter.client.F3Facts;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;

import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.Map;

/**
 * Sections nobody can see are not drawn: those behind a closed wall of full blocks ({@code terrain.occlusion}) and those
 * that are lost in fog completely ({@code terrain.fogCull}). Both are proofs about the box around everything a section
 * shows, made in every frame for where the eye is in that frame. Nothing is guessed from the frame before, so nothing is
 * missing however fast the view turns or a wall falls. The wall that hid a section last is tried first, and that is
 * nearly always enough; looking for a new one has a small share of the time of a frame, and what it does not get to is drawn.
 */
public final class HiddenLand {
    /** Largest wall looked at for a section: the side of one and a bit, because the sight lines spread. */
    private static final int WALL = 400;
    /** Most time a frame looks for new walls. */
    private static final long BUDGET = 250_000;
    private static final float ROOM = 1.0E-3F;

    /** Kept with a mesh: its bounds within the section, and the wall that hid it. */
    public static final class Place {
        final float x0, y0, z0, x1, y1, z1;
        long memory;

        public Place(float[] b) {
            x0 = b[0];
            y0 = b[1];
            z0 = b[2];
            x1 = b[3];
            y1 = b[4];
            z1 = b[5];
        }
    }

    private static boolean walls, fog, over;
    private static long until, frames, asked, walled, fogged;
    private static int searches;

    private HiddenLand() {
    }

    public static boolean wanted() {
        return Feature.TERRAIN_OCCLUSION.on() || Feature.TERRAIN_FOG_CULL.on();
    }

    /** The bounds of all faces of a section, on the thread that builds it. Null: it shows nothing, or nobody asks. */
    public static float[] bounds(Map<ChunkSectionLayer, MeshData> layers) {
        if (!wanted() || layers.isEmpty()) return null;
        float[] b = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        for (MeshData mesh : layers.values()) {
            MeshData.DrawState state = mesh.drawState();
            int size = state.format().getVertexSize(), at = state.format().getOffset(VertexFormatElement.POSITION);
            if (at < 0) return null;
            ByteBuffer v = mesh.vertexBuffer();
            int p = v.position() + at;
            for (int i = 0, n = state.vertexCount(); i < n; i++, p += size) {
                float x = v.getFloat(p), y = v.getFloat(p + 4), z = v.getFloat(p + 8);
                if (!(Math.abs(x) + Math.abs(y) + Math.abs(z) < 1024)) return null; // no number, or a model from far away
                if (x < b[0]) b[0] = x;
                if (y < b[1]) b[1] = y;
                if (z < b[2]) b[2] = z;
                if (x > b[3]) b[3] = x;
                if (y > b[4]) b[4] = y;
                if (z > b[5]) b[5] = z;
            }
        }
        return b[0] <= b[3] ? b : null;
    }

    /** Before the draws of a frame are listed. {@code fogHides}: whether fog can hide land in this frame. */
    public static void begin(boolean fogHides) {
        walls = Feature.TERRAIN_OCCLUSION.on() && Unseen.walls();
        fog = fogHides;
        if (!walls && !fog) return;
        frames++;
        searches = 0;
        until = 0;
        over = false;
    }

    /** What to draw of a section: its mesh, or nothing. */
    public static SectionMesh shown(RenderSection section, SectionMesh mesh) {
        if (!walls && !fog || !(mesh instanceof CompiledSectionMesh m) || m.antimatter$place == null) return mesh;
        try {
            Place p = m.antimatter$place;
            BlockPos at = section.getRenderOrigin();
            double x = at.getX(), y = at.getY(), z = at.getZ();
            asked++;
            if (fog && Fog.hides(x + p.x0, y + p.y0, z + p.z0, x + p.x1, y + p.y1, z + p.z1)) {
                fogged++;
                return CompiledSectionMesh.EMPTY;
            }
            if (!walls) return mesh;
            if ((p.memory & 1) == 0) { // a wall has to be looked for
                if (over || !Unseen.due(p.memory)) return mesh;
                if ((searches++ & 7) == 0) {
                    long now = System.nanoTime();
                    if (until == 0) until = now + BUDGET;
                    else if (now > until) {
                        over = true;
                        return mesh;
                    }
                }
            }
            p.memory = Unseen.prove(p.memory, section.index, x + p.x0 - ROOM, y + p.y0 - ROOM, z + p.z0 - ROOM, x + p.x1 + ROOM, y + p.y1 + ROOM, z + p.z1 + ROOM, WALL);
            if ((p.memory & 1) == 0) return mesh;
            walled++;
            return CompiledSectionMesh.EMPTY;
        } catch (Throwable t) {
            walls = fog = false;
            Guard.fail(Feature.TERRAIN_OCCLUSION, t);
            Guard.fail(Feature.TERRAIN_FOG_CULL, t);
            return mesh;
        }
    }

    private static long f3Frames, f3Asked, f3Hidden;
    private static String f3 = "0 drawn";

    /** For F3: how many of the sections in view are drawn, on average since it was asked last. */
    public static String f3() {
        long n = frames - f3Frames, out = walled + fogged;
        if (n > 0) {
            f3 = F3Facts.part(Math.round((double) (asked - f3Asked - out + f3Hidden) / n), Math.round((double) (asked - f3Asked) / n), "drawn");
            f3Frames = frames;
            f3Asked = asked;
            f3Hidden = out;
        }
        return f3;
    }

    public static String stats() {
        double f = Math.max(1, frames);
        return String.format(Locale.ROOT, "Hidden land: per frame %.0f sections with something to draw in view, %.0f behind walls of blocks, %.0f lost in fog (fog: %s)", asked / f, walled / f, fogged / f, Fog.why());
    }
}
