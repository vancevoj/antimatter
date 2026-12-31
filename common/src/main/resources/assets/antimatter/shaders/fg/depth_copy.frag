// The frame's depth (any depth format) into a plain R32F texture the later passes can sample.
BINDING(0) uniform sampler2D uDepth;
layout(location = 0) out float oDepth;
void main() {
    oDepth = texelFetch(uDepth, ivec2(gl_FragCoord.xy), 0).r;
}
