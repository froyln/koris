#version 120
varying vec2 uv;
uniform sampler2D colortex0;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;

void main() {
    float hand = texture2D(colortex2, uv).a;
    float sceneDepth = texture2D(depthtex0, uv).r;
    float opaqueDepth = texture2D(depthtex1, uv).r;
    bool matches = abs(sceneDepth - 0.5) < 0.000001 && abs(sceneDepth - opaqueDepth) < 0.000001;
    gl_FragColor = hand > 0.5 ? vec4(matches ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0), 1.0)
            : texture2D(colortex0, uv);
}
