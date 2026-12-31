package ee.vance.antimatter.gpu;

/**
 * Bits and types of a target's attachments. Type and encoding values are backend codes: compare them for equality,
 * print them, do not interpret them. Zero means "no such attachment".
 */
public record TargetFormat(int red, int green, int blue, int alpha, int colorType, int colorEncoding, int depthBits,
                           int depthType, int stencilBits, int samples) {
    /** Same color, depth and stencil layout (samples not included). */
    public boolean sameAttachments(TargetFormat o) {
        return red == o.red && green == o.green && blue == o.blue && alpha == o.alpha && colorType == o.colorType
                && colorEncoding == o.colorEncoding && depthBits == o.depthBits && depthType == o.depthType
                && stencilBits == o.stencilBits;
    }
}
