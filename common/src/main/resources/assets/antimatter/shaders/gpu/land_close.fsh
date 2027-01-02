#version 330
#extension GL_ARB_separate_shader_objects : require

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
uniform sampler2D LandBlocks;

layout(location = 0) in vec4 tint;
layout(location = 1) in vec2 uv;
layout(location = 2) in vec3 place;
layout(location = 0) out vec4 color;

float linear(float d, float from, float to) {
    return clamp((d - from) / max(to - from, 0.001), 0.0, 1.0);
}

void main() {
    vec4 c = texture(LandBlocks, uv) * tint;
    if (c.a < 0.1) {
        discard;
    }
    float far = max(length(place.xz), abs(place.y));
    float fog = max(linear(far, LandFogSpan.x, LandFogSpan.y), linear(length(place), LandFogSpan.z, LandFogSpan.w));
    color = vec4(mix(c.rgb, LandFogColor.rgb, fog), c.a);
}
