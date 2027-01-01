#version 150
in vec2 uv;
uniform sampler2D DiffuseSampler;
uniform vec2 InSize;
uniform vec2 BlurDir;
uniform float Radius, RadiusMultiplier;
out vec4 color;
void main() {
    vec2 stepUV = BlurDir / InSize;
    float r = floor(Radius * RadiusMultiplier + 0.5);
    vec4 sum = 0.5 * texture(DiffuseSampler, uv + stepUV * r);
    for (float k = -r + 0.5; k < r; k += 2.0)
        sum += texture(DiffuseSampler, uv + stepUV * k);
    color = sum / (r + 0.5);
}
