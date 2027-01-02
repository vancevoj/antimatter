#version 330
#extension GL_ARB_separate_shader_objects : require

// Menu blur cache: the kept blur into the main target, texel for texel (a draw, so conditional rendering covers it).

uniform sampler2D Source;

layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = texelFetch(Source, ivec2(gl_FragCoord.xy), 0);
}
