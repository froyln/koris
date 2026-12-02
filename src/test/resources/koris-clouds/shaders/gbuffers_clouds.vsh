#version 120

uniform mat4 gbufferModelViewInverse;
uniform float viewWidth;
varying vec2 cloudUV;
varying float inputsValid;

void main() {
    gl_Position = ftransform();
    cloudUV = gl_MultiTexCoord0.xy;
    inputsValid = gbufferModelViewInverse[3][3] == 1.0 && viewWidth > 300.0 ? 1.0 : 0.0;
}
