package ee.vance.antimatter.gl;

import net.minecraft.client.renderer.vertex.*;

/** Reads the game's vertex formats. */
public final class Formats {
    /** On every VertexFormat. */
    public interface Has { Layout am$layout(); }

    private Formats() {
    }

    public static Layout of(VertexFormat f) {
        int position = -1, color = -1, texture = -1, light = -1, normal = -1;
        boolean known = f.getNextOffset() % 4 == 0;
        for (int i = 0; i < f.getElementCount(); i++) {
            VertexFormatElement e = f.getElement(i);
            int at = f.getOffset(i), n = e.getElementCount();
            VertexFormatElement.EnumType t = e.getType();
            switch (e.getUsage()) {
                case POSITION: known &= t == VertexFormatElement.EnumType.FLOAT && n == 3; position = at; break;
                case COLOR: known &= t == VertexFormatElement.EnumType.UBYTE && n == 4; color = at; break;
                case NORMAL: known &= t == VertexFormatElement.EnumType.BYTE && n == 3; normal = at; break;
                case UV:
                    if (e.getIndex() == 0) { known &= t == VertexFormatElement.EnumType.FLOAT && n == 2; texture = at; }
                    else if (e.getIndex() == 1) { known &= t == VertexFormatElement.EnumType.SHORT && n == 2; light = at; }
                    else known = false;
                    break;
                case PADDING: break;
                default: known = false;
            }
            known &= at % 4 == 0 || e.getUsage() == VertexFormatElement.EnumUsage.PADDING;
        }
        known &= position >= 0;
        return new Layout(f.getNextOffset() / 4, position < 0 ? -1 : position / 4, color < 0 ? -1 : color / 4, texture < 0 ? -1 : texture / 4, light < 0 ? -1 : light / 4, normal < 0 ? -1 : normal / 4, known);
    }
}
