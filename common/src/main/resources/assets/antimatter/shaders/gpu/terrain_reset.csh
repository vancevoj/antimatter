#version 430

layout(local_size_x = 64) in;
layout(std430) readonly buffer Tests { int sections[]; };
layout(std430) buffer Visibility { uint visible[]; };
layout(std430) readonly buffer Ranges { ivec2 runs[]; };
layout(std430) writeonly buffer Commands { uint words[]; };

void main() {
    int i = int(gl_GlobalInvocationID.x);
    int n = sections.length();
    if (i >= n || i >= visible.length() || visible[i] == 0u) return;
    // The last box pass only enabled commands for visible boxes. Refresh boxes
    // have no runs. Each run belongs to one test and contains at most one draw.
    visible[i] = 0u;
    int layers = runs.length() / n;
    for (int l = 0; l < min(layers, 32); ++l) {
        int index = i * layers + l;
        if (index >= runs.length()) break;
        ivec2 r = runs[index];
        if (r.y == 1 && r.x >= 0 && r.x < words.length() / 5) {
            words[r.x * 5 + 1] = 0u;
        }
    }
}
