#version 120

/* DRAWBUFFERS:03 */
/* const int colortex3Format = RGBA16; */
uniform sampler2D texture;
uniform sampler2D gaux1;
varying vec2 atlasUV;

void main() {
    gl_FragData[0] = texture2D(texture, atlasUV);
    vec4 clearCloud = texture2D(gaux1, vec2(0.5, 0.5) / 256.0);
    vec4 opaqueCloud = texture2D(gaux1, vec2(17.5, 0.5) / 256.0);
    bool cloudValid = clearCloud.r > 0.99 && clearCloud.a < 0.01 && opaqueCloud.a > 0.99;
    gl_FragData[1] = cloudValid ? vec4(0.35, 0.0, 0.0, 0.75) : vec4(0.0);
}
