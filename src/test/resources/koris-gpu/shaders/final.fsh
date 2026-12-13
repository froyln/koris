#version 430 compatibility
in vec3 marker;
void main() { gl_FragData[0] = vec4(marker, 1); }
