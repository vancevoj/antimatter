#version 150

#moj_import <fog.glsl>

// Vanilla's rendertype_text fragment shader, sampling the map's layer of the atlas array with the map's own UVs.

uniform sampler2DArray Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
flat in int layer;

out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, vec3(texCoord0, float(layer))) * vertexColor * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
