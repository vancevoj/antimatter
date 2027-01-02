#version 460
layout(std140) uniform Place { mat4 Matrix; };
layout(location = 0) in vec2 Position;
layout(location = 1) in vec2 Spot;
layout(location = 2) in vec4 Tint;
layout(location = 0) out vec2 spot;
layout(location = 1) out vec4 tint;
void main() {
    gl_Position = Matrix * vec4(Position, 0.0, 1.0);
    spot = Spot;
    tint = Tint;
}
