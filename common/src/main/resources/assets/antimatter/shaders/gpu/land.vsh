#version 330
#extension GL_ARB_separate_shader_objects : require

// Distant land. No vertex buffer: a corner's number says which rectangle it belongs to (LandMesher writes them).

layout(std140) uniform Projection {
    mat4 ProjMat;
};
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
layout(std140) uniform LandCut {
    uvec4 LandCutRows[512];
};
uniform usamplerBuffer LandSlots;
uniform sampler2D LandLight;

// Weak graphics chips spend nearly all their time for the land on its corners, and what a corner hands on is most of that. So it is little:
// first number: the lit colour, ten bits each. Second: of water what lies under it, in the light that is left down there, and the
// highest bit. Of everything else the side (0 top or below, 1 north, 2 south, 3 west, 4 east) and from bit 3 on what it looks like (LandSkin). Of leaves from bit 9 on the height below
// which they are dark, of a side under grass or snow seven bits of the height of its upper edge and from bit 16 on the colour of what hangs over it.
layout(location = 0) flat out uvec2 told;
layout(location = 1) out vec3 place;

uint tenBits(vec3 c) {
    uvec3 n = uvec3(clamp(c, 0.0, 1.0) * 1023.0 + 0.5);
    return n.r | (n.g << 10u) | (n.b << 20u);
}

vec3 lit(int lamp, int sky) {
    return textureLod(LandLight, vec2((float(lamp) + 0.5) / 16.0, (float(sky) + 0.5) / 16.0), 0.0).rgb;
}

// LandPaint.BEDS
vec3 bed(int kind) {
    if (kind < 4) {
        return kind == 0 ? vec3(0.859, 0.812, 0.639) : kind == 1 ? vec3(0.514, 0.498, 0.494) : kind == 2 ? vec3(0.525, 0.376, 0.263) : vec3(0.627, 0.651, 0.702);
    }
    return kind == 4 ? vec3(0.314, 0.314, 0.322) : kind == 5 ? vec3(0.388, 0.643, 0.584) : kind == 6 ? vec3(0.929, 0.937, 0.937) : vec3(0.310, 0.420, 0.184);
}

// LandPaint.SNOW, and how much of it a crown shows from above in columns of so many blocks (LandSkin.CAPS).
const vec3 SNOW = vec3(0.957, 0.973, 0.973);

float cap(int level) {
    return level == 0 ? 0.95 : level == 1 ? 0.9 : level == 2 ? 0.8 : 0.6;
}

// Of ground that has other sides than tops (LandSkin): what the sides look like, seen from its top, and the other way round.
const vec3 EARTHY = vec3(0.525, 0.376, 0.263);

vec3 sides(int skin, vec3 c, int slope) {
    // Whole blocks of snow: the steeper, the more of what lies below is seen.
    vec3 deep = mix(c * 0.8, vec3(0.51, 0.435, 0.379), clamp(float(slope - 2) * 0.25, 0.0, 0.75));
    return skin == 17 ? mix(c, EARTHY, 0.3) : skin == 22 ? mix(c, EARTHY, 0.8) : skin == 23 ? mix(c, vec3(0.494), 0.55) : skin == 24 ? deep : skin == 25 ? mix(c, vec3(0.553, 0.706, 0.980), 0.8) : c;
}

uint fiveBits(vec3 c) {
    uvec3 n = uvec3(clamp(c, 0.0, 1.0) * 31.0 + 0.5);
    return n.r | (n.g << 5u) | (n.b << 10u);
}

void main() {
    int slot = gl_VertexIndex >> 2;
    int corner = gl_VertexIndex & 3;
    uvec2 head = texelFetch(LandSlots, slot & ~63).xy;
    uvec2 q = texelFetch(LandSlots, slot).xy;
    int level = int(head.y >> 10u) & 31;
    int tileX = int(head.x << 11u) >> 11;
    int tileZ = int(((head.x >> 21u) | (head.y << 11u)) << 11u) >> 11;
    int x = int(q.x & 31u);
    int z = int((q.x >> 5u) & 31u);
    int side = int((q.x >> 20u) & 7u);
    told = uvec2(0u);
    place = vec3(0.0);

    // The first place of a page is no rectangle. Where the game draws a chunk itself, close land steps aside.
    bool none = (slot & 63) == 0;
    if (level <= 2) {
        ivec2 chunk = ivec2(tileX, tileZ) * (2 << level) + (ivec2(x, z) >> (4 - level));
        ivec2 away = abs(chunk - (LandBlock.xz >> 4));
        uint bits = LandCutRows[(chunk.y & 255) * 2 + ((chunk.x >> 7) & 1)][(chunk.x >> 5) & 3];
        none = none || (max(away.x, away.y) < 126 && ((bits >> uint(chunk.x & 31)) & 1u) != 0u);
    }
    if (none) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    int w = int((q.x >> 10u) & 31u) + 1;
    int l = int((q.x >> 15u) & 31u);
    int y = int((q.y >> 16u) & 4095u) - 2048;
    int u = corner >> 1;
    int v = (corner == 1 || corner == 2) ? 1 : 0;
    ivec2 cell = ivec2(x, z);
    int size = 1 << level;
    // A trunk is one or two blocks wide, somewhere in its column.
    ivec2 inside = ivec2(0);
    int skin = int(q.x >> 27u);
    bool trunk = side == 7;
    bool down = side == 0 && ((q.y >> 28u) & 1u) != 0u;
    float shade = 1.0;
    // Which way this corner may grow, see below.
    vec3 grow = vec3(0.0, 0.0, 0.0);
    float lower = 0.0;
    vec3 under = vec3(0.0);
    bool wet = side == 5, below = side == 6;
    int lamp = int((q.x >> 23u) & 15u);
    int deep = int((q.x >> 27u) & 15u);
    if (side >= 5) {
        // The game's water ends a ninth of a block below the next one.
        lower = side == 5 || v == 0 ? 0.1111 : 0.0;
        under = bed(int(q.y >> 29u));
        float part = 0.0;
        if (below) {
            // LandMesher.below: in quarters of a block, and with a second kind of ground
            int fine = int((q.y >> 8u) & 63u);
            deep = fine >> 2;
            part = float(fine & 3) * 0.25;
            under = mix(under, bed((l >> 2) & 7), float(((q.y >> 14u) & 3u) | (((q.y >> 28u) & 1u) << 2u)) / 14.0);
        }
        vec3 rest = lit(max(lamp - deep, 0), max(LandBlock.w - deep, 0));
        under *= part > 0.0 ? mix(rest, lit(max(lamp - deep - 1, 0), max(LandBlock.w - deep - 1, 0)), part) : rest;
    }
    if (side == 0 || side == 5) {
        // What looks down has its corners the other way round.
        u = down ? 1 - u : u;
        cell += ivec2(u * w, v * (l + 1));
        grow = vec3(float(u * 2 - 1), 0.0, float(v * 2 - 1));
        shade = down ? 0.5 : 1.0;
    } else {
        int drop = side == 6 ? int(q.y & 255u) : l | (int(q.y >> 30u) << 5);
        y -= v * drop;
        if (trunk) {
            inside = ivec2((w - 1) & 3, ((w - 1) >> 2) & 3);
            size = 1 + ((w - 1) >> 4);
            w = 1;
            skin += 32;
        }
        side = side == 6 ? (l & 3) + 1 : trunk ? int((q.y >> 28u) & 3u) + 1 : side;
        if (side == 1) {
            cell += ivec2((1 - u) * w, 0);
            grow = vec3(float(1 - u * 2), float(-v), 0.0);
        } else if (side == 2) {
            cell += ivec2(u * w, 1);
            grow = vec3(float(u * 2 - 1), float(-v), 0.0);
        } else if (side == 3) {
            cell += ivec2(0, u * w);
            grow = vec3(0.0, float(-v), float(u * 2 - 1));
        } else {
            cell += ivec2(1, (1 - u) * w);
            grow = vec3(0.0, float(-v), float(1 - u * 2));
        }
        shade = side <= 2 ? 0.8 : 0.6;
    }

    ivec2 ground = ivec2(tileX, tileZ) * (32 << level) + ivec2(x, z) * (1 << level) + inside + (cell - ivec2(x, z)) * size - LandBlock.xz;
    place = vec3(float(ground.x), float(y - LandBlock.y) - lower, float(ground.y)) - LandPart.xyz;
    // Large and small rectangles meet without sharing corners. A third of a pixel over the edge, and no hair of sky shows between them.
    place += grow * length(place) * LandPart.w * 0.35;
    if (below) {
        // Ground seen through the water of a real chunk: like the ground everywhere under this water, so no edge shows.
        told = uvec2(tenBits(under), uint(side) | (16u << 3u));
    } else {
        vec3 color = vec3(float((q.y >> 11u) & 31u) / 31.0, float((q.y >> 5u) & 63u) / 63.0, float(q.y & 31u) / 31.0);
        bool upper = side == 0 && !down;
        vec3 other = color;
        // A side under grass or snow has two colours: what hangs over its edge, and what is below. How much there is of the second is in land.fsh too.
        bool grown = side != 0 && !trunk && (skin == 17 || skin == 18 || skin == 28 || skin == 31);
        bool layers = grown || (side != 0 && !trunk && skin == 22);
        vec3 rim = color;
        vec3 body = color;
        if (grown) {
            body = skin == 28 ? mix(EARTHY, vec3(0.494), 0.294) : skin == 31 ? mix(EARTHY, vec3(0.494), 0.67) : EARTHY;
            color = mix(rim, body, skin == 17 ? 0.3 : skin == 18 ? 0.8 : skin == 28 ? 0.85 : 0.92);
        } else if (layers) {
            rim = SNOW;
            body = clamp((color - 0.2 * SNOW) / 0.8, 0.0, 1.0);
        }
        if (!wet && !trunk) {
            if (skin >= 8 && skin < 16) {
                vec3 white = mix(color, SNOW, cap(level));
                vec3 green = mix(color, SNOW, level > 0 ? 0.1 : 0.0);
                color = upper ? white : green;
                other = upper ? green : white;
            } else {
                other = upper ? sides(skin, color, int(q.y >> 29u)) : skin >= 22 && skin <= 25 ? SNOW : rim;
            }
        }
        color *= shade;
        if (!wet && !trunk && !down) {
            // A step far away is thinner than a pixel, and whether the middle of a pixel meets its white top or its dark side changes with every movement of the eye.
            // So before it gets that thin both take the colour the two have together, from this height: how much is seen of either follows from how steep it is.
            float away = length(place);
            float up = max(-place.y, 0.0) / away;
            float ahead = sqrt(1.0 - up * up);
            // Trees hide each other's lower parts: of a wood one sees more tops than of a single tree.
            float seen = skin < 16 ? 1.4 * up : up;
            float block = 1.0 / (away * LandPart.w);
            // The shade of the sides one looks at from here.
            float dull = (0.6 * abs(place.x) + 0.8 * abs(place.z)) / (abs(place.x) + abs(place.z) + 0.001);
            int steps = int((q.y >> 28u) & 3u);
            float share = 1.0;
            float thin;
            if (upper) {
                int slope = int(q.y >> 29u);
                share = slope == 0 ? 1.0 : seen / (seen + 0.07 * exp2(float(slope)) * ahead + 0.00001);
                vec2 way = abs(place.xz) / (float(size) * vec2(float(w), float(l + 1)));
                vec2 across = abs(place.zx) / (float(size) * vec2(float(w), float(l + 1)));
                thin = block * away * min(up / max(max(way.x, way.y), 0.001), 1.3 / max(max(across.x, across.y), 0.001));
            } else {
                float run = float(size) * (skin < 16 ? 2.0 : steps == 0 ? 1.0 : steps == 1 ? 2.0 : steps == 2 ? 4.0 : 8.0);
                float high = float(l | (int(q.y >> 30u) << 5));
                share = seen * run / (seen * run + 0.75 * high * ahead + 0.00001);
                thin = min(min(up * run, high * ahead), 1.3 * float(w * size) * abs(side <= 2 ? place.z : place.x) / away) * block;
            }
            vec3 both = upper ? mix(other * dull, color, share) : mix(color * dull / shade, other, share);
            // Not at once behind the real chunks, whose steps are sharp: there a block is still some pixels wide. And never all of it: a little of the snow on the branches is still told apart.
            float even = 0.88 * (1.0 - smoothstep(0.8, 2.4, thin)) * (1.0 - smoothstep(1.2, 4.5, block));
            color = mix(color, both, even);
            if (layers) {
                color = mix(body * shade, both, even);
                rim = mix(rim * shade, both, even);
            }
        }
        skin = upper && skin >= 8 && skin < 16 ? 24 : skin;
        // The lower part of a tree that is a pillar lies in the dark below its crown (LandMesher.thick).
        uint thick = (q.y >> 28u) & 3u;
        if (!wet && !trunk && skin < 16 && side != 0 && thick != 0u) {
            skin |= ((int((q.y >> 16u) & 4095u) - (thick == 1u ? 4 : thick == 2u ? 6 : 10)) & 1023) << 6 | 0x10000;
        }
        vec3 light = lit(lamp, LandBlock.w);
        told = uvec2(tenBits(color * light), wet ? tenBits(under) | 0x80000000u : uint(side | (skin << 3)));
        if (layers) {
            told.y |= (((q.y >> 16u) & 127u) << 9u) | (fiveBits(rim * light) << 16u);
        }
    }
    // While a real chunk is still coming in piece by piece, its water must not lie over this one: twice the water is too blue. Nearer to the eye
    // by less than a thousandth it is the same picture, and it is in front.
    gl_Position = ProjMat * LandTurn * vec4(wet ? place * 0.9992 : place, 1.0);
}
