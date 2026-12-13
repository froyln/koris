#version 430 compatibility
#define TILE 4
layout(local_size_x=TILE, local_size_y=2) in;
const vec2 workGroupsRender = vec2(0.5, 1.0);
layout(std430,binding=0) buffer Results { uint data[]; };
layout(rgba8,binding=0) uniform writeonly image2D outputImage;
void main() {
    atomicAdd(data[0], 1u);
    imageStore(outputImage, ivec2(gl_GlobalInvocationID.xy), vec4(0,1,0,1));
}
