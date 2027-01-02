#version 330
#extension GL_ARB_separate_shader_objects : require

// Green blends towards a per-pixel half-step value (k + 0.5) / 255 by the blue channel: catches rounding differences.
// gl_FragCoord rows equal texture rows on both GL and Vulkan behind renderpearl (docs/SHADERS.md).

layout(location = 0) in vec4 vColor;

layout(location = 0) out vec4 fragColor;

void main() {
    float k = mod(floor(gl_FragCoord.x) * 3.0 + floor(gl_FragCoord.y) * 7.0, 256.0);
    fragColor = vec4(vColor.r, mix(vColor.g, (k + 0.5) / 255.0, vColor.b), vColor.b, vColor.a);
}
