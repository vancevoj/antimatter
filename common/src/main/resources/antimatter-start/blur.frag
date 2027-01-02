#version 460
// The average of the pixels to both sides, two at a time: a look between two pixels gives their middle. tint: which way, and how far in steps of 1/255.
uniform sampler2D Sheet;
layout(location = 0) in vec2 spot;
layout(location = 1) in vec4 tint;
layout(location = 0) out vec4 color;
void main() {
    vec2 one = tint.xy / vec2(textureSize(Sheet, 0));
    float far = round(tint.z * 255.0);
    vec3 sum = texture(Sheet, spot + one * far).rgb * 0.5;
    for (float at = 0.5 - far; at < far; at += 2.0) sum += texture(Sheet, spot + one * at).rgb;
    color = vec4(sum / (far + 0.5), 1.0);
}
