// Where a source pixel lands at the target time: static world by the two cameras, entity pixels also moved by their
// velocity times the time between the source frame and the target. Returns (x, y) in target pixels, z = view depth
// (clip w) at the target, which is <= 0 behind the camera.
layout(std140) uniform Params {
    mat4 uInvMs;  // source frame (P V)^-1
    mat4 uMt;     // target camera P V
    vec4 uDcam;   // xyz: cam_s - cam_t, w: seconds from the source frame to the target time
    vec4 uSize;   // width, height
};
BINDING(0) uniform sampler2D uDepth;
BINDING(1) uniform sampler2D uColor;
BINDING(2) uniform sampler2D uVel;

vec3 landing(ivec2 p) {
    vec3 r = unproject(uInvMs, (vec2(p) + 0.5) / uSize.xy * 2.0 - 1.0, texelFetch(uDepth, p, 0).r);
    vec4 v = texelFetch(uVel, p, 0);
    if (v.a > 0.5) {
        r += v.xyz * uDcam.w;
    }
    vec4 c = uMt * vec4(r + uDcam.xyz, 1.0);
    if (c.w <= 1e-4) {
        return vec3(-1e6, -1e6, -1.0);
    }
    return vec3((c.xy / c.w * 0.5 + 0.5) * uSize.xy, c.w);
}
