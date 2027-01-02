// Camera-relative world position of a source pixel: ndc -> (P V)^-1 -> divide by w.
vec3 unproject(mat4 invM, vec2 ndc, float depth01) {
    vec4 r = invM * vec4(ndc, depth01 * 2.0 - 1.0, 1.0);
    return r.xyz / r.w;
}
