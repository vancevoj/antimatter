package ee.vance.antimatter.rendercore;

/** Frame counter for the render core (advanced at the swap). Render thread only. */
public final class Frames {
    private static long frame;

    private Frames() {
    }

    public static long frame() {
        return frame;
    }

    /** RenderSystem.flipFrame. */
    public static void endFrame() {
        Submit.endFrame();
        FastShader.inSetFilter = false; // in case a setFilter body threw
        FastShader.inVboDraw = false; // in case a VertexBuffer draw threw
        FastShader.forgetPrograms();
        frame++;
    }
}
