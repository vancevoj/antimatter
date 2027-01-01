package ee.vance.antimatter.early;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.lwjgl.system.MemoryStack;

import static org.lwjgl.opengl.GL32C.*;

/** The renderer gets every binding back when the menu pass is over. */
final class WindowState {
    private WindowState() { }
    private static void toggle(int cap, boolean on) {
        if (on) {
            glEnable(cap);
        } else {
            glDisable(cap);
        }
    }

    public static final class Saved {
        private final int program, vao, array, active, drawFb, readFb, logicMode, depthFunc, cullMode, frontFace;
        private final int unpack, alignment, length, skipRows, skipPixels;
        private final int[] tex = new int[16];
        private final int[] blend = new int[6];
        private final int[] viewport = new int[4];
        private final int[] scissorBox = new int[4];
        private final boolean blendOn, depthOn, depthMask, cullOn, scissorOn, logicOn, polyOn;
        private final boolean[] mask = new boolean[4];
        private final float[] clear = new float[4];
        private final double clearDepth;
        private final float polyFactor, polyUnits;
        private final int units;

        public Saved(int units) {
            this.units = Math.min(16, units);
            program = glGetInteger(GL_CURRENT_PROGRAM);
            vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
            array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
            active = glGetInteger(GL_ACTIVE_TEXTURE);
            for (int u = 0; u < this.units; u++) {
                glActiveTexture(GL_TEXTURE0 + u);
                tex[u] = glGetInteger(GL_TEXTURE_BINDING_2D);
            }
            glActiveTexture(active);
            drawFb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            readFb = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
            blendOn = glIsEnabled(GL_BLEND);
            blend[0] = glGetInteger(GL_BLEND_SRC_RGB);
            blend[1] = glGetInteger(GL_BLEND_DST_RGB);
            blend[2] = glGetInteger(GL_BLEND_SRC_ALPHA);
            blend[3] = glGetInteger(GL_BLEND_DST_ALPHA);
            blend[4] = glGetInteger(GL_BLEND_EQUATION_RGB);
            blend[5] = glGetInteger(GL_BLEND_EQUATION_ALPHA);
            depthOn = glIsEnabled(GL_DEPTH_TEST);
            depthFunc = glGetInteger(GL_DEPTH_FUNC);
            depthMask = glGetBoolean(GL_DEPTH_WRITEMASK);
            cullOn = glIsEnabled(GL_CULL_FACE);
            cullMode = glGetInteger(GL_CULL_FACE_MODE);
            frontFace = glGetInteger(GL_FRONT_FACE);
            scissorOn = glIsEnabled(GL_SCISSOR_TEST);
            logicOn = glIsEnabled(GL_COLOR_LOGIC_OP);
            logicMode = glGetInteger(GL_LOGIC_OP_MODE);
            polyOn = glIsEnabled(GL_POLYGON_OFFSET_FILL);
            polyFactor = glGetFloat(GL_POLYGON_OFFSET_FACTOR);
            polyUnits = glGetFloat(GL_POLYGON_OFFSET_UNITS);
            try (MemoryStack st = MemoryStack.stackPush()) {
                IntBuffer ib = st.mallocInt(4);
                glGetIntegerv(GL_VIEWPORT, ib);
                ib.get(viewport);
                ib.clear();
                glGetIntegerv(GL_SCISSOR_BOX, ib);
                ib.get(scissorBox);
                ByteBuffer bb = st.malloc(4);
                glGetBooleanv(GL_COLOR_WRITEMASK, bb);
                for (int i = 0; i < 4; i++) {
                    mask[i] = bb.get(i) != 0;
                }
                FloatBuffer fb = st.mallocFloat(4);
                glGetFloatv(GL_COLOR_CLEAR_VALUE, fb);
                fb.get(clear);
            }
            clearDepth = glGetDouble(GL_DEPTH_CLEAR_VALUE);
            unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
            alignment = glGetInteger(GL_UNPACK_ALIGNMENT);
            length = glGetInteger(GL_UNPACK_ROW_LENGTH);
            skipRows = glGetInteger(GL_UNPACK_SKIP_ROWS);
            skipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            glActiveTexture(GL_TEXTURE0);
        }

        /**
         * Binds what was bound before. A name that is gone since (the early screen laid out again for a new window size
         * deletes the replay's objects, which the frames before the hand-over left bound) binds 0 instead of failing with
         * GL_INVALID_OPERATION.
         */
        public void restore() {
            glUseProgram(program == 0 || glIsProgram(program) ? program : 0);
            glBindVertexArray(vao == 0 || glIsVertexArray(vao) ? vao : 0);
            glBindBuffer(GL_ARRAY_BUFFER, array == 0 || glIsBuffer(array) ? array : 0);
            for (int u = 0; u < units; u++) {
                glActiveTexture(GL_TEXTURE0 + u);
                glBindTexture(GL_TEXTURE_2D, tex[u] == 0 || glIsTexture(tex[u]) ? tex[u] : 0);
            }
            glActiveTexture(active);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFb == 0 || glIsFramebuffer(drawFb) ? drawFb : 0);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, readFb == 0 || glIsFramebuffer(readFb) ? readFb : 0);
            toggle(GL_BLEND, blendOn);
            glBlendFuncSeparate(blend[0], blend[1], blend[2], blend[3]);
            glBlendEquationSeparate(blend[4], blend[5]);
            toggle(GL_DEPTH_TEST, depthOn);
            glDepthFunc(depthFunc);
            glDepthMask(depthMask);
            toggle(GL_CULL_FACE, cullOn);
            glCullFace(cullMode);
            glFrontFace(frontFace);
            toggle(GL_SCISSOR_TEST, scissorOn);
            glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
            toggle(GL_COLOR_LOGIC_OP, logicOn);
            glLogicOp(logicMode);
            toggle(GL_POLYGON_OFFSET_FILL, polyOn);
            glPolygonOffset(polyFactor, polyUnits);
            glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            glColorMask(mask[0], mask[1], mask[2], mask[3]);
            glClearColor(clear[0], clear[1], clear[2], clear[3]);
            glClearDepth(clearDepth);
            glPixelStorei(GL_UNPACK_ALIGNMENT, alignment);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, length);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, skipRows);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, skipPixels);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack == 0 || glIsBuffer(unpack) ? unpack : 0);
        }
    }

}
