#version 430 compatibility
layout(local_size_x=1) in;
layout(std430,binding=0) buffer Results { uint data[]; };
layout(rgba8,binding=0) uniform readonly image2D outputImage;
void main() {
    if (imageLoad(outputImage, ivec2(0)).g == 1.0 && data[0] > 0u) atomicAdd(data[4], 1u);
}
