#version 120

/* DRAWBUFFERS:02 */
uniform sampler2D colortex3;
varying vec2 screenUV;

void main() {
    vec4 terrain = texture2D(colortex3, screenUV);
    bool terrainValid = abs(terrain.r - 0.35) < 0.01 && abs(terrain.a - 0.75) < 0.01;
    gl_FragData[0] = vec4(0.2, 0.4, 0.6, 1.0);
    gl_FragData[1] = terrainValid ? vec4(0.7, 0.3, 0.2, 0.5) : vec4(0.0);
}
