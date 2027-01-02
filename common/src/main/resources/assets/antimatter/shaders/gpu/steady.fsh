#version 330
#extension GL_ARB_separate_shader_objects : require

// Anti-aliasing over several frames. The world was drawn moved by a part of a pixel, another one in every frame. Here it goes back to its place and is
// added to what the last frames have shown there, followed by its depth to where it stood then. What is thinner than a pixel, the edge of far snow for
// example, is so drawn as strongly as it covers the pixel, and no longer there in one frame and gone in the next. The picture of the world may be
// smaller than the window: then the looks of several frames fill its pixels.

uniform sampler2D World;
uniform sampler2D Depth;
uniform sampler2D Before;
uniform sampler2D Dry;

layout(std140) uniform Steady {
    mat4 Back;
    // xy: size of the world's picture, zw: of the window
    vec4 Sizes;
    // xy: how far this frame was moved, in its own pixels; z: how much it counts at least; w: 1 when there is a last frame
    vec4 Moved;
    // x: 1 when nearer is a larger depth; y: 1 when Dry is the world before rain and snow, 2 when its z and w say how much of them falls here; z: 1 when the eye stands still
    vec4 More;
};

layout(location = 0) out vec4 fragColor;

vec3 into(vec3 c) { return vec3(dot(c, vec3(0.25, 0.5, 0.25)), dot(c, vec3(0.5, 0.0, -0.5)), dot(c, vec3(-0.25, 0.5, -0.25))); }
vec3 out_of(vec3 c) { return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z); }

// Sharp between the pixels: what was moved many times must not become soft by it.
vec4 before(vec2 uv) {
    vec2 size = Sizes.zw, p = uv * size, c = floor(p - 0.5) + 0.5, f = p - c;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f)), w1 = 1.0 + f * f * (-2.5 + 1.5 * f), w2 = f * (0.5 + f * (2.0 - 1.5 * f)), w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w12 = w1 + w2, a = (c - 1.0) / size, m = (c + w2 / w12) / size, b = (c + 2.0) / size;
    vec4 s = texture(Before, vec2(m.x, a.y)) * (w12.x * w0.y) + texture(Before, vec2(a.x, m.y)) * (w0.x * w12.y) + texture(Before, m) * (w12.x * w12.y)
           + texture(Before, vec2(b.x, m.y)) * (w3.x * w12.y) + texture(Before, vec2(m.x, b.y)) * (w12.x * w3.y);
    return s / (w12.x * w0.y + w0.x * w12.y + w12.x * w12.y + w3.x * w12.y + w12.x * w3.y);
}

void main() {
    vec2 uv = gl_FragCoord.xy / Sizes.zw, at = uv * Sizes.xy + Moved.xy;
    ivec2 mid = ivec2(floor(at)), last = ivec2(Sizes.xy) - 1;
    vec2 scale = Sizes.zw / Sizes.xy;
    vec3 sum = vec3(0.0), mean = vec3(0.0), square = vec3(0.0), low = vec3(1e9), high = vec3(-1e9);
    float all = 0.0, seen = 0.0;
    // The pixel it lies in, the three beside it on the side it leans to, and the two opposite.
    ivec2 lean = ivec2(at.x - float(mid.x) < 0.5 ? -1 : 1, at.y - float(mid.y) < 0.5 ? -1 : 1);
    ivec2 around[6] = ivec2[6](ivec2(0), ivec2(lean.x, 0), ivec2(0, lean.y), lean, ivec2(-lean.x, 0), ivec2(0, -lean.y));
    float nearest = More.x > 0.5 ? 0.0 : 1.0;
    for (int i = 0; i < 6; i++) {
        ivec2 t = mid + around[i];
        vec3 c = into(texelFetch(World, clamp(t, ivec2(0), last), 0).rgb);
        if (i < 4) {
            float d = texelFetch(Depth, clamp(t, ivec2(0), last), 0).r;
            nearest = More.x > 0.5 ? max(nearest, d) : min(nearest, d);
        }
        vec2 off = (vec2(t) + 0.5 - at) * scale;
        // Like a bell curve: the square of the square of 1 - 0.42 d.
        float w = max(1.0 - 0.42 * dot(off, off), 0.0);
        w *= w;
        w *= w;
        sum += c * w;
        all += w;
        seen = max(seen, w);
        mean += c;
        square += c * c;
        low = min(low, c);
        high = max(high, c);
    }
    vec3 now = all > 1e-4 ? sum / all : into(texelFetch(World, clamp(mid, ivec2(0), last), 0).rgb);
    mean /= 6.0;
    vec3 wide = sqrt(max(square / 6.0 - mean * mean, vec3(0.0)));

    vec4 was = Back * vec4(uv, nearest, 1.0);
    vec2 from = was.xy / was.w;
    if (Moved.w < 0.5 || was.w <= 0.0 || any(lessThan(from, vec2(0.0))) || any(greaterThan(from, vec2(1.0)))) {
        fragColor = vec4(out_of(now), 1.0 / 64.0);
        return;
    }
    vec4 old = before(from);
    vec3 o = into(max(old.rgb, vec3(0.0)));
    // What cannot be here any more, because something has moved away or come, is drawn to what stands around the pixel now.
    vec3 room = wide * (More.z > 0.5 ? 1.75 : 1.25) + 0.004, from_mean = o - mean, over = abs(from_mean / room);
    float out_by = max(over.x, max(over.y, over.z));
    if (out_by > 1.0) o = mean + from_mean / out_by;
    o = clamp(o, low - 0.002, high + 0.002);

    float count = clamp(old.a * 64.0, 0.0, 63.0) / max(1.0, out_by > 1.0 ? min(out_by, 4.0) : 1.0);
    float share = max(Moved.z, 1.0 / (count + 1.0));
    // A frame that has no look close to this pixel says less about it.
    share *= clamp(seen * 1.15, 0.12, 1.0);
    // Rain and snow fall: they are where they are now, and nowhere else a moment later.
    if (More.y > 0.5) {
        vec4 dry = texelFetch(Dry, clamp(mid, ivec2(0), last), 0);
        float falls = More.y > 1.5 ? dry.z + dry.w : 4.0 * abs(into(dry.rgb).x - into(texelFetch(World, clamp(mid, ivec2(0), last), 0).rgb).x);
        share = max(share, min(0.75, falls));
    }
    fragColor = vec4(max(out_of(mix(o, now, share)), vec3(0.0)), (count + 1.0) / 64.0);
}
