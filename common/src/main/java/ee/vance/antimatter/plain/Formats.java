package ee.vance.antimatter.plain;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

/** Builds a vertex format element by element, as later versions do. */
public final class Formats {
    private final ImmutableMap.Builder<String, VertexFormatElement> elements = ImmutableMap.builder();

    public static Formats builder() { return new Formats(); }

    public Formats add(String name, VertexFormatElement e) {
        elements.put(name, e);
        return this;
    }

    public VertexFormat build() { return new VertexFormat(elements.build()); }
}
