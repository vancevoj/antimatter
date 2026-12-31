#version 150

#moj_import <fog.glsl>

// Vanilla's rendertype_text vertex shader for map quads drawn from Antimatter's map atlas. The map quad's vertex color
// is always white in vanilla, so the color bytes carry the atlas layer instead (red low byte, green high byte) and the
// color is the constant white vanilla would have read. Everything else is the same expression in the same order.

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;

uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat3 IViewRotMat;
uniform int FogShape;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;
flat out int layer;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexDistance = fog_distance(ModelViewMat, IViewRotMat * Position, FogShape);
    vertexColor = vec4(1.0) * texelFetch(Sampler2, UV2 / 16, 0);
    texCoord0 = UV0;
    layer = int(round(Color.r * 255.0)) + 256 * int(round(Color.g * 255.0));
}
