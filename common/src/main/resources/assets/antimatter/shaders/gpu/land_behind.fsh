#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 1.21.1: the land has a depth of its own (LandDraw), so what the game has drawn is asked for here.

layout(std140) uniform LandView {
    mat4 LandTurn;
    ivec4 LandBlock;
    vec4 LandPart;
    vec4 LandFogColor;
    vec4 LandFogSpan;
    vec4 LandWater;
    vec4 LandGame;
    vec4 LandPictures[80];
};
uniform sampler2D GameDepth;
uniform sampler2D LandBlocks;

layout(location = 0) flat in uvec2 told;
layout(location = 1) in vec3 place;
layout(location = 0) out vec4 color;

// The picture of still water at this place, as fine as the game would take it.
vec4 surface(vec2 a, vec2 b) {
    vec2 texels = vec2(textureSize(LandBlocks, 0)) * LandWater.zw;
    a *= texels;
    b *= texels;
    float lod = 0.5 * log2(max(max(dot(a, a), dot(b, b)), 1.0));
    return textureLod(LandBlocks, LandWater.xy + fract(place.xz + LandPart.xz) * LandWater.zw, lod);
}

// How dark it is between the leaves.
const float DEPTH = 0.42;

// The picture of a block at this place against its own mean, 1: as bright as that. LandPictures: where it lies in the game's picture of all blocks, and one
// through its mean, and how many coarser pictures of it there are. As fine as the game would take it, so with the distance it turns into the mean by itself. (0): there is none.
vec3 picture(int skin, int side, vec3 at, out float whole) {
    vec4 where = LandPictures[skin * 2];
    vec4 mean = LandPictures[skin * 2 + 1];
    whole = 1.0;
    if (where.z == 0.0) {
        return vec3(1.0);
    }
    vec2 uv = side == 0 ? at.xz : side <= 2 ? vec2(at.x, -at.y) : vec2(at.z, -at.y);
    vec2 texels = vec2(textureSize(LandBlocks, 0)) * where.zw;
    vec2 a = dFdx(uv) * texels;
    vec2 b = dFdy(uv) * texels;
    float lod = 0.5 * log2(max(max(dot(a, a), dot(b, b)), 1.0));
    vec4 t = textureLod(LandBlocks, where.xy + fract(uv) * where.zw, min(lod, mean.w));
    // The player may have fewer coarse pictures, or none. What is finer than a pixel then is the mean.
    float coarse = clamp(lod - mean.w, 0.0, 1.0);
    whole = mix(t.a, 1.0, coarse);
    return mix(t.rgb * mean.rgb, vec3(1.0), coarse);
}

vec3 fromTenBits(uint n) {
    return vec3(float(n & 1023u), float((n >> 10u) & 1023u), float((n >> 20u) & 1023u)) / 1023.0;
}

float linear(float d, float from, float to) {
    return clamp((d - from) / max(to - from, 0.001), 0.0, 1.0);
}

float grain(vec3 at) {
    vec3 p = fract(at * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.x + p.y) * p.z);
}

vec4 land() {
    float d = length(place);
    vec2 a = dFdx(place.xz);
    vec2 b = dFdy(place.xz);
    vec3 color = fromTenBits(told.x);
    bool wet = (told.y >> 31u) != 0u;
    if (wet) {
        // Water as the game draws it: its moving picture in the biome's colour, over what lies below.
        vec4 water = surface(a, b);
        color = mix(fromTenBits(told.y), color * water.rgb, water.a);
    }
    int skin = int((told.y >> 3u) & 63u);
    if (!wet && (skin < 16 || skin >= 32)) {
        // Leaves with the dark between them, and bark.
        vec3 at = place + LandPart.xyz;
        float whole;
        vec3 leaf = picture(skin, int(told.y & 7u), at, whole);
        // The game draws whatever is at least half there.
        color *= mix(vec3(DEPTH), leaf, clamp(whole * 2.0, 0.0, 1.0));
        // Below the crown of a tree that is only a pillar.
        if ((told.y & 0x80000u) != 0u && ((int(floor(at.y)) + LandBlock.y + 2048 - int((told.y >> 9u) & 1023u)) & 1023) >= 512) {
            color *= 0.6;
        }
    }
    if (!wet && skin >= 16 && skin < 32) {
        int side = int(told.y & 7u);
        bool layers = side != 0 && (skin == 17 || skin == 18 || skin == 22 || skin == 28 || skin == 31);
        vec3 rim = vec3(float((told.y >> 16u) & 31u), float((told.y >> 21u) & 31u), float((told.y >> 26u) & 31u)) / 31.0;
        vec3 body = color;
        color = layers ? mix(rim, body, skin == 17 ? 0.3 : skin == 28 ? 0.85 : skin == 31 ? 0.92 : 0.8) : body;
        // The pictures of the ground, for whoever wants to see more than colours, as long as a block is some pixels wide.
        float close = LandGame.z * smoothstep(2.0, 6.0, 1.0 / (d * LandPart.w));
        if (close > 0.0) {
            vec3 at = place + LandPart.xyz;
            float whole;
            // Under the earth lies stone. What is seen from far away is the mean of both, so here each takes its own colour back.
            int row = (int((told.y >> 9u) & 127u) - 1 - int(floor(at.y)) - LandBlock.y) & 127;
            bool deep = skin == 31 && row >= 4;
            if (skin == 31) {
                body *= (deep ? vec3(0.494) : vec3(0.525, 0.376, 0.263)) / vec3(0.504, 0.455, 0.418);
            }
            int which = deep ? 20 : layers ? 19 : side == 0 && skin >= 22 && skin <= 25 ? 24 : skin == 23 ? 20 : skin;
            vec3 rich = body * picture(which, side, at, whole);
            if (layers && row == 0) {
                // The uppermost block: grass and snow hang down over it as far as they do in the game.
                vec3 blade = picture(29, side, at, whole);
                rich = mix(rich, rim * (skin == 22 ? vec3(1.0) : blade), whole);
            }
            color = mix(color, rich, close);
        }
    }
    // Every block is a little lighter or darker than the next one, as long as a block is larger than a pixel.
    float fine = 1.0 - linear(d * LandPart.w, 0.35, 1.0);
    if (fine > 0.0 && !wet) {
        int side = int(told.y & 7u);
        vec3 inward = side == 0 ? vec3(0.0, -1.0, 0.0) : side == 1 ? vec3(0.0, 0.0, 1.0) : side == 2 ? vec3(0.0, 0.0, -1.0) : side == 3 ? vec3(1.0, 0.0, 0.0) : vec3(-1.0, 0.0, 0.0);
        vec3 block = floor(place + LandPart.xyz + inward * 0.01) + vec3(LandBlock.xyz & ivec3(1023));
        color *= 1.0 + (grain(block) - 0.5) * (skin < 16 ? 0.26 : 0.14) * fine;
    }
    float far = max(length(place.xz), abs(place.y));
    float fog = max(linear(far, LandFogSpan.x, LandFogSpan.y), linear(d, LandFogSpan.z, LandFogSpan.w));
    return vec4(mix(color, LandFogColor.rgb, fog), 1.0);
}

void main() {
    // Whoever is nearer is seen. A real chunk may be there in part only, its deep ground before its surface: then the land is still over it.
    // Where both show the same place the real one wins. LandGame: near and far of the game's projection.
    float game = texelFetch(GameDepth, ivec2(gl_FragCoord.xy), 0).r;
    if (game < 1.0) {
        float real = 2.0 * LandGame.x * LandGame.y / (LandGame.y + LandGame.x - (2.0 * game - 1.0) * (LandGame.y - LandGame.x));
        if (real < 1.01 / gl_FragCoord.w + 2.0) {
            discard;
        }
    }
    color = land();
}
