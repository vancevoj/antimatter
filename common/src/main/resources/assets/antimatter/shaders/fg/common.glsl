// Shared by every frame generation shader. The backend prepends the #version line and these defines:
//   BINDING(n)  layout(binding = n) where the driver has it (GL 4.2 or ARB_shading_language_420pack), else nothing
//               (the backend then sets the same unit through the API). Vulkan: binding n of descriptor set 0.
//   COMPUTE     defined for the GL 4.3 compute path.
// Parameters live in one std140 block per program (binding 0), like a Vulkan uniform buffer.

// Camera-relative world position of a source pixel: ndc -> (P V)^-1 -> divide by w.
vec3 unproject(mat4 invM, vec2 ndc, float depth01) {
    vec4 r = invM * vec4(ndc, depth01 * 2.0 - 1.0, 1.0);
    return r.xyz / r.w;
}
