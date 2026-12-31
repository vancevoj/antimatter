// One instanced box per rendered entity (camera-relative bounds at the frame's partial tick) and its velocity.
layout(std140) uniform Params {
    mat4 uM;      // P * V of the frame
    mat4 uInvM;
    vec4 uSize;   // target width, height
};
layout(location = 0) in vec3 iMin;
layout(location = 1) in vec3 iMax;
layout(location = 2) in vec3 iVel;
flat out vec3 vMin;
flat out vec3 vMax;
flat out vec3 vVel;
const int CORNER[36] = int[36](0, 2, 1, 1, 2, 3, 4, 5, 6, 5, 7, 6, 0, 1, 4, 1, 5, 4,
                              2, 6, 3, 3, 6, 7, 0, 4, 2, 2, 4, 6, 1, 3, 5, 3, 7, 5);
void main() {
    int c = CORNER[gl_VertexID];
    vec3 f = vec3(float(c & 1), float((c >> 1) & 1), float((c >> 2) & 1));
    gl_Position = uM * vec4(mix(iMin, iMax, f), 1.0);
    vMin = iMin;
    vMax = iMax;
    vVel = iVel;
}
