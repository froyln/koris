#version 120

/* DRAWBUFFERS:02 */
uniform sampler2D gaux1;
uniform int instanceId;
varying vec2 cloudUV;
varying float inputsValid;

void main() {
    if (texture2D(gaux1, cloudUV).a < 0.1) discard;
    gl_FragData[0] = vec4(0.65, 0.08, 0.45, 1.0);
    gl_FragData[1] = inputsValid > 0.5 && instanceId == 0 ? vec4(0.25, 0.75, 0.5, 1.0) : vec4(0.0);
}
