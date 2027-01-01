#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Source;
layout(std140) uniform Blur {
    vec4 Axis;
};
layout(location = 0) out vec4 result;

void main() {
    vec2 center = gl_FragCoord.xy / vec2(textureSize(Source, 0));
    int radius = int(Axis.z);
    vec4 sum = vec4(0.0);
    for (int i = 0; i < radius; ++i) {
        float displacement = float(2 * i - radius) + 0.5;
        sum += texture(Source, center + displacement * Axis.xy);
    }
    vec4 last = texture(Source, center + Axis.z * Axis.xy);
    result = (sum * 2.0 + last) / (2.0 * Axis.z + 1.0);
}
