#version 120
const float shadowDistance = 48.0;

uniform mat4 gbufferModelViewInverse;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;
varying vec3 shadowUV;
uniform mat4 shadowProjectionInverse;
uniform mat4 shadowModelViewInverse;
varying vec2 atlasUV;

void main() {
    vec4 point = vec4(1.0, 2.0, 3.0, 1.0);
    bool validProjection = length(shadowProjectionInverse * (shadowProjection * point) - point) < 0.001;
    bool validView = length(shadowModelViewInverse * (shadowModelView * point) - point) < 0.001;
    gl_Position = validProjection && validView ? ftransform() : vec4(2.0, 2.0, 2.0, 1.0);
    vec4 worldRelative = gbufferModelViewInverse * gl_ModelViewMatrix * gl_Vertex;
    vec4 lightClip = shadowProjection * shadowModelView * worldRelative;
    shadowUV = lightClip.xyz * 0.5 + 0.5;
    atlasUV = gl_MultiTexCoord0.xy;
}
