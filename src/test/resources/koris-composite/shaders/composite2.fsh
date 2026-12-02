#version 120

/* DRAWBUFFERS:01 */
const bool colortex1Clear = false;
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
varying vec2 screenUV;

void main() {
    vec4 material = texture2D(colortex2, screenUV);
    float prior = texture2D(colortex1, screenUV).r;
    bool valid = abs(material.r - 0.7) < 0.01 && abs(material.a - 0.5) < 0.01;
    gl_FragData[0] = valid ? vec4(texture2D(colortex0, screenUV).brg, 1.0) : vec4(0.0);
    gl_FragData[1] = vec4(min(prior + 0.125, 1.0), 0.0, 0.0, 1.0);
}
