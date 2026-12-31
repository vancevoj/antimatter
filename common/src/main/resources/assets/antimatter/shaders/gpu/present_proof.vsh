#version 330
#extension GL_ARB_separate_shader_objects : require

// Direct present exactness proof: positions are already in clip space.

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vColor;

void main() {
    gl_Position = vec4(Position, 1.0);
    vColor = Color;
}
