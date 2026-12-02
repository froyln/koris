#version 120
#include "id-color.glsl"
void main() {
    gl_FragColor = vec4(blockColor(), 1.0);
}
