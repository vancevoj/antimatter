#version 150

// Exact copy of the captured icon: integer texel fetch (no filtering), binary alpha (cells with any
// partial alpha never get here), and the captured depth moved by the z difference between capture and draw.
uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform float DepthOrigin;

flat in ivec2 cellOffset;

out vec4 fragColor;

void main() {
    ivec2 t = ivec2(gl_FragCoord.xy) + cellOffset;
    vec4 c = texelFetch(Sampler0, t, 0);
    if (c.a == 0.0) {
        discard;
    }
    fragColor = c;
    gl_FragDepth = gl_FragCoord.z + (texelFetch(Sampler1, t, 0).r - DepthOrigin);
}
