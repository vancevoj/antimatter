#version 330
#extension GL_ARB_separate_shader_objects : require

// The loading screen in the window before the game (early/LoadingWindow): rectangles in clip space, a colour for every corner.

layout(location = 0) in vec2 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vColor;

void main() {
    gl_Position = vec4(Position, 0.0, 1.0);
    vColor = Color;
}
