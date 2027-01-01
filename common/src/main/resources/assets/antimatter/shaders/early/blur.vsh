#version 150
in vec3 Position;
uniform vec2 InSize;
out vec2 uv;
void main() {
    uv = Position.xy / InSize;
    gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
}
