#version 120

uniform sampler2D colortex0;
uniform mat4 gbufferProjection;
uniform mat4 gbufferProjectionInverse;
varying vec2 screenUV;

void main() {
    vec4 point = vec4(0.125, 0.25, -0.5, 1.0);
    bool validCamera = length(gbufferProjectionInverse * (gbufferProjection * point) - point) < 0.001;
    gl_FragColor = validCamera ? texture2D(colortex0, screenUV) : vec4(0.0, 1.0, 1.0, 1.0);
}
