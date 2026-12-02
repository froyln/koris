#version 120
#include "id-color.glsl"
uniform sampler2D shadowcolor0;
varying vec2 shadowUV;
varying float validQuad;

void main() {
    vec3 color = blockColor();
    vec4 caster = texture2D(shadowcolor0, shadowUV);
    if (mod(gl_FragCoord.y, 32.0) < 10.0 && caster.a < 0.75) color = 1.0 - caster.rgb;
    gl_FragColor = vec4(validQuad > 0.99 ? color : vec3(1.0, 0.5, 0.0), 1.0);
}
