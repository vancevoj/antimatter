#version 330
#extension GL_ARB_separate_shader_objects : require

// Render scale upscale: one full-screen triangle from the vertex index (no vertex buffer).

void main() {
    vec2 p = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
