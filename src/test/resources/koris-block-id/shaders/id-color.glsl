varying float blockId;

vec3 blockColor() {
    if (blockId == 210.0) return vec3(1.0, 0.0, 0.0);
    if (blockId == 213.0) return vec3(1.0, 1.0, 0.0);
    if (blockId == 3.0) return vec3(0.0, 1.0, 0.0);
    if (blockId == 211.0) return vec3(0.0, 0.0, 1.0);
    if (blockId == 212.0) return vec3(1.0, 0.0, 1.0);
    return vec3(0.15);
}
