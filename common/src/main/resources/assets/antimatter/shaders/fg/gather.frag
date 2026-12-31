// GL 3.3 path: for each target pixel, search the source pixel that lands on it (fixed-point iteration from three
// seeds, as in iterative image warping). Several hits: the nearest wins. No hit: a hole (disocclusion).
layout(location = 0) out vec4 oColor;   // rgb, a = 1 when found
layout(location = 1) out float oDepth;  // view depth at the target, 0 = hole

bool search(vec2 q, vec2 start, out ivec2 hit, out vec2 err, out float w) {
    vec2 p = start;
    ivec2 lim = ivec2(uSize.xy) - 1;
    for (int i = 0; i < 8; i++) {
        ivec2 ip = clamp(ivec2(floor(p)), ivec2(0), lim);
        vec3 t = landing(ip);
        vec2 e = q - t.xy;
        if (t.z > 0.0 && dot(e, e) < 0.36) {
            hit = ip;
            err = e;
            w = t.z;
            return true;
        }
        p = vec2(ip) + 0.5 + e;
    }
    return false;
}

void main() {
    vec2 q = gl_FragCoord.xy;
    vec3 own = landing(ivec2(q));
    vec2 m = own.z > 0.0 ? own.xy - q : vec2(0.0);
    vec2 seeds[3] = vec2[3](q, q - m, q + m);
    float best = 1e30;
    vec3 colour = vec3(0.0);
    for (int s = 0; s < 3; s++) {
        ivec2 hit;
        vec2 err;
        float w;
        if (search(q, seeds[s], hit, err, w) && w < best) {
            best = w;
            colour = texture(uColor, (vec2(hit) + 0.5 + err) / uSize.xy).rgb;
        }
    }
    bool found = best < 1e29;
    oColor = vec4(colour, found ? 1.0 : 0.0);
    oDepth = found ? best : 0.0;
}
