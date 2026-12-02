#version 120

varying vec2 atlasUV;

void main() {
    gl_Position = ftransform();
    atlasUV = gl_MultiTexCoord0.xy;
}
