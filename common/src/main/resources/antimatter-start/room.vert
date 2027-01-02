#version 460
layout(std140) uniform Place { mat4 Matrix; };
layout(location = 0) in vec3 Position;
layout(location = 0) out vec3 way;
void main() {
    gl_Position = Matrix * vec4(Position, 1.0);
    way = Position;
}
