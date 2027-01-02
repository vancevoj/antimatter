#version 330
#extension GL_ARB_separate_shader_objects : require

// The finished mean on its way to the window, with a little of the contrast back that the mean takes from fine texture. Never brighter or darker than what stands beside it.

uniform sampler2D Mean;

layout(std140) uniform Show {
    // x: the neighbours' weight at most, negative
    vec4 Sharp;
};

layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy), last = textureSize(Mean, 0) - 1;
    vec3 c = texelFetch(Mean, p, 0).rgb;
    vec3 u = texelFetch(Mean, min(p + ivec2(0, 1), last), 0).rgb, d = texelFetch(Mean, max(p - ivec2(0, 1), ivec2(0)), 0).rgb;
    vec3 r = texelFetch(Mean, min(p + ivec2(1, 0), last), 0).rgb, l = texelFetch(Mean, max(p - ivec2(1, 0), ivec2(0)), 0).rgb;
    vec3 lo = min(c, min(min(u, d), min(l, r))), hi = max(c, max(max(u, d), max(l, r)));
    vec3 w = sqrt(clamp(min(lo, 1.0 - hi) / max(hi, vec3(1.0 / 256.0)), 0.0, 1.0)) * Sharp.x;
    fragColor = vec4(clamp((c + w * (u + d + l + r)) / (1.0 + 4.0 * w), lo, hi), 1.0);
}
