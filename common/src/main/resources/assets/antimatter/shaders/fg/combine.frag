// Both reprojected sources -> one world image at the target time, holes filled from the background, then the HUD of
// the HUD frame on top, exactly as the late latch does it: V + (world - W) * T * vignette.
layout(std140) uniform Params {
    vec4 uSize;     // width, height
    vec4 uWeight;   // x: weight of source 0, y: weight of source 1, z: 1 = HUD vignette rebuild, w: 1 = count holes
    vec4 uVig;      // vignette colour
};
BINDING(0) uniform sampler2D uC0;
BINDING(1) uniform sampler2D uZ0;
BINDING(2) uniform sampler2D uC1;
BINDING(3) uniform sampler2D uZ1;
BINDING(4) uniform sampler2D uHudV;    // the HUD frame: rgb as shown, a = world transmittance
BINDING(5) uniform sampler2D uHudW;    // the HUD frame's world layer
BINDING(6) uniform sampler2D uVignette;
layout(location = 0) out vec4 oColor;

// Resolved world colour and depth at a pixel (depth 0 = hole).
vec4 resolve(ivec2 p, out float z) {
    vec4 c0 = texelFetch(uC0, p, 0);
    vec4 c1 = texelFetch(uC1, p, 0);
    float z0 = texelFetch(uZ0, p, 0).r;
    float z1 = texelFetch(uZ1, p, 0).r;
    bool v0 = z0 > 0.0 && uWeight.x >= 0.0;
    bool v1 = z1 > 0.0 && uWeight.y >= 0.0;
    if (v0 && v1) {
        if (abs(z0 - z1) < 0.03 * min(z0, z1) + 0.05) {
            z = min(z0, z1);
            float w = uWeight.y / max(1e-6, uWeight.x + uWeight.y);
            return vec4(mix(c0.rgb, c1.rgb, w), 1.0);
        }
        z = min(z0, z1);
        return vec4(z0 < z1 ? c0.rgb : c1.rgb, 1.0);
    }
    if (v0) {
        z = z0;
        return vec4(c0.rgb, 1.0);
    }
    if (v1) {
        z = z1;
        return vec4(c1.rgb, 1.0);
    }
    z = 0.0;
    return vec4(0.0);
}

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    ivec2 lim = ivec2(uSize.xy) - 1;
    float z;
    vec4 c = resolve(px, z);
    if (uWeight.w > 0.5) {
        // Hole counting pass: only holes produce fragments (an occlusion query counts them).
        if (z > 0.0) {
            discard;
        }
        oColor = vec4(0.0);
        return;
    }
    if (z <= 0.0) {
        // Disocclusion: what appears is behind what moved away, so take the farthest valid neighbour.
        float far = 0.0;
        vec3 fill = texelFetch(uHudW, px, 0).rgb;
        const vec2 DIRS[8] = vec2[8](vec2(1, 0), vec2(-1, 0), vec2(0, 1), vec2(0, -1),
                                     vec2(0.7071, 0.7071), vec2(-0.7071, 0.7071), vec2(0.7071, -0.7071), vec2(-0.7071, -0.7071));
        const float RADII[4] = float[4](2.0, 5.0, 11.0, 24.0);
        for (int r = 0; r < 4; r++) {
            for (int d = 0; d < 8; d++) {
                ivec2 q = clamp(px + ivec2(DIRS[d] * RADII[r]), ivec2(0), lim);
                float zq;
                vec4 cq = resolve(q, zq);
                if (zq > far) {
                    far = zq;
                    fill = cq.rgb;
                }
            }
            if (far > 0.0 && r >= 1) {
                break;
            }
        }
        c = vec4(fill, 1.0);
    }
    vec4 v = texelFetch(uHudV, px, 0);
    vec3 w0 = texelFetch(uHudW, px, 0).rgb;
    vec3 g = vec3(v.a);
    if (uWeight.z > 0.5) {
        g *= vec3(1.0) - texture(uVignette, vec2(gl_FragCoord.x / uSize.x, 1.0 - gl_FragCoord.y / uSize.y)).rgb * uVig.rgb;
    }
    oColor = vec4(clamp(v.rgb + (c.rgb - w0) * g, 0.0, 1.0), 1.0);
}
