#version 330
#extension GL_ARB_separate_shader_objects : require

// Real chunks seen from far away (LandClose writes their corners, 24 bytes each). Like the land they have no vertex buffer.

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
uniform usamplerBuffer LandSlots;
uniform sampler2D LandLight;

layout(location = 0) out vec4 tint;
layout(location = 1) out vec2 uv;
layout(location = 2) out vec3 place;

void main() {
    ivec2 origin = ivec2(texelFetch(LandSlots, 0).xy);
    uvec2 a = texelFetch(LandSlots, gl_VertexIndex * 3).xy;
    uvec2 b = texelFetch(LandSlots, gl_VertexIndex * 3 + 1).xy;
    uvec2 c = texelFetch(LandSlots, gl_VertexIndex * 3 + 2).xy;
    ivec3 whole = ivec3(int(a.x & 65535u), int(a.x >> 16u), int(a.y & 65535u));
    if (((c.x >> 24u) & 1u) != 0u) {
        whole -= ivec3(greaterThan(whole, ivec3(32767))) * 65536;
    }
    vec3 part = vec3(float(c.x & 255u), float((c.x >> 8u) & 255u), float((c.x >> 16u) & 255u)) / 256.0;
    place = vec3(whole + ivec3(origin.x, -2048, origin.y) - LandBlock.xyz) + part - LandPart.xyz;
    vec2 light = vec2(float((a.y >> 20u) & 15u), float((a.y >> 16u) & 15u));
    tint = vec4(float(b.x & 255u), float((b.x >> 8u) & 255u), float((b.x >> 16u) & 255u), float(b.x >> 24u)) / 255.0;
    tint.rgb *= textureLod(LandLight, (light + 0.5) / 16.0, 0.0).rgb;
    uv = vec2(float(c.y & 65535u), float(c.y >> 16u)) / 65535.0;
    gl_Position = ProjMat * LandTurn * vec4(place, 1.0);
}
