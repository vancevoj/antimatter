#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 1.21.1: the land's depth as the game counts it, so clouds, rain and water know what is in front of them.

layout(std140) uniform LandSpans {
    vec4 LandNearFar;
};
uniform sampler2D LandDepth;

void main() {
    float d = texelFetch(LandDepth, ivec2(gl_FragCoord.xy), 0).r;
    if (d >= 1.0) {
        discard;
    }
    float n = LandNearFar.x;
    float f = LandNearFar.y;
    float gameNear = LandNearFar.z;
    float gameFar = LandNearFar.w;
    float away = 2.0 * f * n / (f + n - (d * 2.0 - 1.0) * (f - n));
    float z = (gameFar + gameNear - 2.0 * gameFar * gameNear / away) / (gameFar - gameNear);
    // Never as far as the empty sky, else the sky's own depth would win.
    gl_FragDepth = min(z * 0.5 + 0.5, 0.9999997);
}
