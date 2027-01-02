#version 460
uniform samplerCube Walls;
layout(location = 0) in vec3 way;
layout(location = 0) out vec4 color;
void main() {
    color = texture(Walls, way);
}
