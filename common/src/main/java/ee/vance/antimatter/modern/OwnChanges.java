package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.level.SectionUpdateRenderState;

import java.util.List;

/**
 * Blocks the player placed or broke are in the picture of the same frame. The game builds changed sections after the
 * frame is drawn: on the render thread with "Chunk updates: by player" (then the next picture has them), otherwise by
 * the workers (one or more pictures later). Here the player's sections are built and sent before the land is drawn, as
 * long as that is quick: how long it took lately decides how many fit into a frame. What does not fit goes the game's way.
 */
public final class OwnChanges {
    private static final long ROOM = 700_000L;
    /** Also when it was too slow lately, one is tried after this time: the first sections of a session are slow. */
    private static final long AGAIN = 2_000_000_000L;
    private static long spent, usual = 300_000, tried, most;

    private OwnChanges() {
    }

    /** Render thread, the camera is in its place, nothing is drawn yet. */
    public static void before(LevelRenderer lr, List<SectionUpdateRenderState> changed) {
        if (changed.isEmpty() || !Feature.OWN_CHANGES.on()) return;
        SectionRenderDispatcher d = lr.sectionRenderDispatcher();
        if (d == null || lr.viewArea() == null) return;
        spent = 0;
        boolean any = false;
        try {
            for (int i = 0; i < changed.size(); i++) {
                SectionUpdateRenderState s = changed.get(i);
                if (!s.playerChanged()) continue;
                RenderSection section = lr.viewArea().getSections().getValue(s.sectionNode());
                if (section == null || !now(section, s.region())) continue;
                changed.remove(i--);
                any = true;
            }
            if (!any) return;
            d.lock();
            try {
                d.uploadTerrainBuffersToGpu();
            } finally {
                d.unlock();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.OWN_CHANGES, t); // what is still in the list is built the game's way
        }
    }

    private static boolean now(RenderSection section, RenderSectionRegion region) {
        long t = System.nanoTime();
        if (spent + usual > ROOM && (spent > 0 || t - tried < AGAIN)) {
            return false;
        }
        tried = t;
        section.compileSync(region);
        t = System.nanoTime() - t;
        spent += t;
        usual += (t - usual) / 8;
        most = Math.max(most, t);
        return true;
    }
}
