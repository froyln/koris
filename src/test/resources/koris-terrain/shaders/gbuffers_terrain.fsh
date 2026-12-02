#version 120

/* DRAWBUFFERS:0 */
uniform sampler2D texture;
uniform sampler2D lightmap;
varying float validCamera;
varying vec2 atlasUV;
varying vec2 lightUV;

void main() {
    vec4 albedo = texture2D(texture, atlasUV) * gl_Color;
    vec3 lighting = texture2D(lightmap, lightUV).rgb;
    vec3 tint = validCamera > 0.5 ? vec3(1.0, 0.15, 0.8) : vec3(0.0, 1.0, 0.0);
    gl_FragData[0] = vec4(albedo.rgb * lighting * tint, albedo.a);
}
