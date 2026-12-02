#version 120

uniform mat4 gbufferProjectionInverse;
uniform mat4 gbufferModelView;
uniform mat4 gbufferModelViewInverse;
uniform vec3 cameraPosition;
varying float validCamera;
varying vec2 atlasUV;
varying vec2 lightUV;

void main() {
    vec4 point = vec4(0.125, 0.25, -0.5, 1.0);
    float projectionError = length(gbufferProjectionInverse * (gl_ProjectionMatrix * point) - point);
    float modelViewError = length(gbufferModelViewInverse * (gbufferModelView * point) - point);
    validCamera = projectionError < 0.001 && modelViewError < 0.001 && cameraPosition.y > 0.0 ? 1.0 : 0.0;
    gl_Position = ftransform();
    gl_FrontColor = gl_Color;
    atlasUV = gl_MultiTexCoord0.xy;
    lightUV = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
}
