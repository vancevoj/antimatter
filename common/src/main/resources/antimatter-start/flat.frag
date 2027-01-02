#version 460
uniform sampler2D Sheet;
layout(location = 0) in vec2 spot;
layout(location = 1) in vec4 tint;
layout(location = 0) out vec4 color;
void main() {
    color = texture(Sheet, spot) * tint;
    if (color.a == 0.0) discard;
}
