#version 120
#define cloudMotion

/* RENDERTARGETS:0, 2 */
uniform sampler2D colortex0;
uniform sampler2D colortex1;
varying vec2 screenUV;

void main() {
    vec3 scene = texture2D(colortex0, screenUV).rgb;
    gl_FragData[0] = vec4(1.0 - scene.r, 0.5 * scene.g, scene.b, 1.0);
    gl_FragData[1] = vec4(texture2D(colortex1, screenUV).r, 0.0, 0.0, 0.25);
}
