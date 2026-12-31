// Pixels whose scene position lies inside an entity's box take that entity's world velocity (blocks per second).
layout(std140) uniform Params {
    mat4 uM;
    mat4 uInvM;
    vec4 uSize;
};
BINDING(0) uniform sampler2D uDepth;
flat in vec3 vMin;
flat in vec3 vMax;
flat in vec3 vVel;
layout(location = 0) out vec4 oVel;
void main() {
    float d = texelFetch(uDepth, ivec2(gl_FragCoord.xy), 0).r;
    vec3 r = unproject(uInvM, gl_FragCoord.xy / uSize.xy * 2.0 - 1.0, d);
    if (any(lessThan(r, vMin)) || any(greaterThan(r, vMax))) {
        discard;
    }
    oVel = vec4(vVel, 1.0);
}
