// The two reprojected world images are combined before the live hand and HUD.
uniform vec4 uSize;     // width, height
uniform vec4 uWeight;   // x: weight of source 0, y: weight of source 1, z: 1 = HUD vignette rebuild, w: 1 = count holes

uniform sampler2D uC0;
uniform sampler2D uZ0;
uniform sampler2D uC1;
uniform sampler2D uZ1;
uniform sampler2D uHudW;    // the HUD frame's world layer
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
    oColor = vec4(c.rgb, 1.0);
}
