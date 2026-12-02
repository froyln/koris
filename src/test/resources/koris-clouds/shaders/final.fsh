#version 120

uniform sampler2D colortex0;
uniform sampler2D colortex2;
varying vec2 screenUV;

void main() {
    vec3 scene = texture2D(colortex0, screenUV).rgb;
    vec3 cloud = texture2D(colortex2, screenUV).rgb;
    bool matches = length(cloud - vec3(0.25, 0.75, 0.5)) < 0.02;
    gl_FragColor = vec4(matches ? vec3(1.0, 0.15, 0.8) : scene, 1.0);
}
