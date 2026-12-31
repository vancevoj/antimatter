// Standard motion vectors of a real frame: pixel offset from this frame to the previous one (the input DLSS and
// FSR frame generation expect, with the depth copy and the HUD-less world layer).
layout(std140) uniform Params {
    mat4 uInvMb;  // this frame
    mat4 uMa;     // previous frame
    vec4 uDcam;   // xyz: cam_b - cam_a, w: seconds from a to b
    vec4 uSize;
};
BINDING(0) uniform sampler2D uDepth;
BINDING(2) uniform sampler2D uVel;
layout(location = 0) out vec2 oMotion;
void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    vec3 r = unproject(uInvMb, gl_FragCoord.xy / uSize.xy * 2.0 - 1.0, texelFetch(uDepth, px, 0).r);
    vec4 v = texelFetch(uVel, px, 0);
    if (v.a > 0.5) {
        r -= v.xyz * uDcam.w;
    }
    vec4 c = uMa * vec4(r + uDcam.xyz, 1.0);
    vec2 prev = (c.xy / c.w * 0.5 + 0.5) * uSize.xy;
    oMotion = c.w > 0.0 ? prev - gl_FragCoord.xy : vec2(0.0);
}
