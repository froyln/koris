#version 120

#define translucency
#ifndef translucency
/* DRAWBUFFERS:02 */
#else
/* DRAWBUFFERS:03 */
#endif
uniform sampler2D texture;
varying vec2 atlasUV;

void main() {
    vec4 texel = texture2D(texture, atlasUV);
    gl_FragData[0] = vec4(0.05 * texel.r, 0.25, 1.0, 0.5);
    gl_FragData[1] = vec4(0.8, 0.0, 0.0, 0.375);
}
