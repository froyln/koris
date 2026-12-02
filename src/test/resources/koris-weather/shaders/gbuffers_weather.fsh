#version 120
/* DRAWBUFFERS:02 */
varying vec2 uv;
uniform sampler2D tex;
void main() {
    if (texture2D(tex, uv).a < 0.25) discard;
    gl_FragData[0] = vec4(0.0, 0.0, 0.0, 1.0);
    gl_FragData[1] = vec4(1.0, 0.0, 1.0, 1.0);
}
