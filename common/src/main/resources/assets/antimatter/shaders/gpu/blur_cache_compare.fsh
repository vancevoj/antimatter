#version 330
#extension GL_ARB_separate_shader_objects : require

// Menu blur cache: a fragment survives only where this frame's unblurred image differs from the one the kept blur was
// made from, so the occlusion query around this draw counts the differing pixels (0: the kept blur is this frame's).
// Colour writes are off in the pipeline.

uniform sampler2D Current;
uniform sampler2D Kept;

layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    if (texelFetch(Current, p, 0) == texelFetch(Kept, p, 0)) {
        discard;
    }
    fragColor = vec4(0.0);
}
