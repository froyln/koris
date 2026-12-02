#version 120

uniform sampler2D tex;
uniform sampler2DShadow shadowtex0;
uniform sampler2DShadow shadowtex1;
uniform sampler2DShadow shadowcolor0;
varying vec3 shadowUV;
varying vec2 atlasUV;

void main() {
    vec4 albedo = texture2D(tex, atlasUV);
    vec3 biasAdjusted = shadowUV - vec3(0.0, 0.0, 0.001);
    float lit = shadow2D(shadowtex0, biasAdjusted).r;
    float opaqueLit = shadow2D(shadowtex1, biasAdjusted).r;
    vec4 tint = shadow2D(shadowcolor0, biasAdjusted);
    vec3 diagnostic = lit > 0.5 ? vec3(1.0, 0.15, 0.8)
            : opaqueLit > 0.5 && abs(tint.a - 0.5) < 0.01 ? tint.rgb : vec3(0.05, 0.8, 1.0);
    gl_FragColor = vec4(albedo.rgb * diagnostic, albedo.a);
}
