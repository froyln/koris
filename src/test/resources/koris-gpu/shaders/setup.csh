#version 430 compatibility
layout(local_size_x=1) in;
const ivec3 workGroups = ivec3(1,1,1);
layout(std430,binding=0) buffer Results { uint data[]; };
void main() {
    data[0] = 0u;
    data[1] = 3u;
    data[2] = 1u;
    data[3] = 1u;
    data[4] = 0u;
    data[5] = 0u;
}
