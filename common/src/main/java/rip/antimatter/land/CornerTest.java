package rip.antimatter.land;

import rip.antimatter.core.Log;
import rip.antimatter.gpu.CommandEncoder;
import rip.antimatter.gpu.GpuBuffer;
import rip.antimatter.gpu.GpuDevice;
import rip.antimatter.gpu.GpuFormat;
import rip.antimatter.gpu.GpuTexture;
import rip.antimatter.gpu.MultiDraw;
import rip.antimatter.gpu.OcclusionQuery;
import rip.antimatter.gpu.Pipeline;
import rip.antimatter.gpu.PipelineDesc;
import rip.antimatter.gpu.RenderPass;
import rip.antimatter.gpu.RenderTarget;

/**
 * Distant land brings no corners to the graphics card, it goes by their numbers alone. On a GeForce 210 nothing of it was to be seen while the same land
 * with real corners was there. So the driver is asked once: four rectangles of a list whose sizes depend on their numbers, and how many pixels they
 * cover. Where that is wrong the numbers come from a buffer.
 */
final class CornerTest {
    /** Lab: fail = the test says no; blind = the first way draws nothing at all. */
    static final String LAB = System.getProperty("antimatter.lab.corners", "");
    private static final int[] SLOTS = {0, 3, 5, 7};
    private static Boolean passed;

    private CornerTest() {
    }

    /** What the rectangles cover when every corner has its number. */
    static int expected() {
        int n = 0;
        for (int s : SLOTS) n += s + 1;
        return n;
    }

    static boolean passes(GpuDevice d, GpuBuffer corners) {
        if (passed != null) return passed;
        long plain = LAB.equals("fail") ? 0 : count(d, corners, false);
        passed = plain == expected();
        if (!passed) Log.info("Distant land: this driver does not number the corners of a list of draws as it should (" + plain + " of " + expected() + " pixels), so their numbers come from a buffer ("
                + count(d, corners, true) + " of " + expected() + ")");
        return passed;
    }

    private static long count(GpuDevice d, GpuBuffer corners, boolean numbered) {
        GpuTexture color = d.createTexture("corner test", GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.RGBA8, 16, 1);
        try (RenderTarget to = d.createTarget("corner test", color, null);
             Pipeline p = d.createPipeline(PipelineDesc.of("corner test", "corner_test").numbered(numbered));
             OcclusionQuery q = d.createOcclusionQuery(); MultiDraw draws = new MultiDraw(SLOTS.length)) {
            for (int s : SLOTS) draws.add(6, 0, s * 4);
            RenderPass pass = d.encoder().beginPass(to, 0, 0, 16, 1, CommandEncoder.CLEAR_COLOR, 0, 0, 0, 0, 1);
            pass.setPipeline(p);
            pass.setIndexBuffer(corners, RenderPass.IndexType.U16);
            pass.beginQuery(q);
            pass.multiDrawIndexed(draws);
            pass.endQuery();
            pass.end();
            return q.await();
        } finally {
            color.close();
        }
    }
}
