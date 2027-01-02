#version 330
#extension GL_ARB_separate_shader_objects : require

// Does the driver number the corners of draws that bring none (land/CornerTest)? Rectangle n covers n + 1 of sixteen pixels.

void main() {
    int slot = gl_VertexIndex >> 2;
    int corner = gl_VertexIndex & 3;
    float x = corner >= 2 ? float(slot + 1) : 0.0;
    float y = (corner == 1 || corner == 2) ? 1.0 : -1.0;
    gl_Position = vec4(x / 8.0 - 1.0, y, 0.0, 1.0);
}
