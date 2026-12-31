#version 150

// Antimatter GUI icon atlas. Position is already in NDC (computed on the CPU from the GUI projection),
// UV0 carries the whole-pixel offset from the window pixel to the atlas cell texel.
in vec3 Position;
in vec2 UV0;

flat out ivec2 cellOffset;

void main() {
    gl_Position = vec4(Position, 1.0);
    cellOffset = ivec2(UV0);
}
