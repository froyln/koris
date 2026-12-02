#version 120

uniform sampler2D colortex0;
uniform sampler2D colortex3;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
varying vec2 screenUV;

void main() {
    vec4 material = texture2D(colortex3, screenUV);
    vec3 color = texture2D(colortex0, screenUV).rgb;
    float sceneDepth = texture2D(depthtex0, screenUV).r;
    float opaqueDepth = texture2D(depthtex1, screenUV).r;
    if (material.r < 0.5) {
        gl_FragColor = vec4(color, 1.0);
        return;
    }
    bool materialValid = abs(material.r - 0.8) < 0.01 && abs(material.a - 0.375) < 0.01;
    bool depthValid = sceneDepth + 0.001 < opaqueDepth && opaqueDepth < 0.999;
    bool blendValid = color.r > 0.12 && color.b > color.r + 0.05;
    gl_FragColor = materialValid && depthValid && blendValid
            ? vec4(color, 1.0) : vec4(1.0, 0.0, 0.0, 1.0);
}
