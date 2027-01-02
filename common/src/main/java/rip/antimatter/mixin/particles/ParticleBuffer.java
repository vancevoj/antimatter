package rip.antimatter.mixin.particles;

import rip.antimatter.fx.Particles;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.*;

/** Four ordinary billboard vertices. Near a flush, let the game grow or draw the buffer. */
@Mixin(Tessellator.class)
abstract class ParticleBuffer implements Particles.Sink {
    @Shadow private int[] rawBuffer;
    @Shadow private int vertexCount, rawBufferIndex, addedVertices, brightness, color, drawMode;
    @Shadow private boolean isDrawing, hasNormals, hasTexture, hasBrightness, hasColor;
    @Shadow private double xOffset, yOffset, zOffset, textureU, textureV;

    @Override public boolean am$particle(float x, float y, float z, float a, float b, float c, float d, float e,
            float u, float v, float right, float bottom) {
        if (!isDrawing || drawMode != 7 || hasNormals || !hasBrightness || !hasColor || rawBuffer == null
                || rawBufferIndex > rawBuffer.length - 96 || (vertexCount & 3) != 0) return false;
        hasTexture = true;
        textureU = u;
        textureV = bottom;
        int i = rawBufferIndex;
        am$point(i,      x - a - d, y - b, z - c - e, right, bottom);
        am$point(i + 8,  x - a + d, y + b, z - c + e, right, v);
        am$point(i + 16, x + a + d, y + b, z + c + e, u, v);
        am$point(i + 24, x + a - d, y - b, z + c - e, u, bottom);
        rawBufferIndex += 32;
        vertexCount += 4;
        addedVertices += 4;
        return true;
    }

    @Unique private void am$point(int i, float x, float y, float z, float u, float v) {
        rawBuffer[i] = Float.floatToRawIntBits((float)(x + xOffset));
        rawBuffer[i + 1] = Float.floatToRawIntBits((float)(y + yOffset));
        rawBuffer[i + 2] = Float.floatToRawIntBits((float)(z + zOffset));
        rawBuffer[i + 3] = Float.floatToRawIntBits(u);
        rawBuffer[i + 4] = Float.floatToRawIntBits(v);
        rawBuffer[i + 5] = color;
        rawBuffer[i + 7] = brightness;
    }
}
