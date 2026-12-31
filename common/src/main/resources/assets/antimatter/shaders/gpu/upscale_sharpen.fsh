#version 330
#extension GL_ARB_separate_shader_objects : require

// Render scale upscale with contrast adaptive sharpening (after the idea of AMD FidelityFX CAS): the scaled image is
// read with bilinear filtering at the output pixel and one source texel up, down, left and right. The smallest and
// largest of the five set how much sharpening the pixel takes: flat areas take the full amount, strong edges (whose
// brightest sample is close to the ceiling or darkest close to the floor) take less, so edges gain contrast without
// ringing. The result is the centre minus a weighted share of the four neighbours, normalised so flat colour stays,
// and held inside the range of the five samples so no edge gets a bright or dark halo past its neighbours.

uniform sampler2D Source;

layout(std140) uniform Upscale {
    // xy: source uv per output pixel; zw: one source texel in uv
    vec4 Map;
    // x: neighbour weight at full sharpening (negative, -0.125 to -0.2); yz: largest uv inside the image; w: unused
    vec4 Sharp;
};

layout(location = 0) out vec4 fragColor;

vec4 tap(vec2 uv) {
    return texture(Source, min(uv, Sharp.yz));
}

void main() {
    vec2 uv = gl_FragCoord.xy * Map.xy;
    vec4 centre = tap(uv);
    vec3 c = centre.rgb;
    vec3 up = tap(uv + vec2(0.0, Map.w)).rgb;
    vec3 down = tap(uv - vec2(0.0, Map.w)).rgb;
    vec3 right = tap(uv + vec2(Map.z, 0.0)).rgb;
    vec3 left = tap(uv - vec2(Map.z, 0.0)).rgb;

    vec3 lo = min(c, min(min(up, down), min(left, right)));
    vec3 hi = max(c, max(max(up, down), max(left, right)));
    // headroom to the nearer end of the range relative to the brightest sample: near 1 when flat, near 0 at hard edges
    vec3 amount = sqrt(clamp(min(lo, 1.0 - hi) / max(hi, vec3(1.0 / 256.0)), 0.0, 1.0));
    vec3 weight = amount * Sharp.x;
    vec3 rgb = (c + weight * (up + down + left + right)) / (1.0 + 4.0 * weight);
    fragColor = vec4(clamp(rgb, lo, hi), centre.a);
}
