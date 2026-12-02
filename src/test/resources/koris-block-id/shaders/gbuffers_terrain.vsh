#version 120
attribute vec4 mc_Entity;
attribute vec4 mc_midTexCoord;
varying float validQuad;
uniform mat4 gbufferModelViewInverse;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;
varying float blockId;
varying vec2 shadowUV;

void main() {
    gl_Position = ftransform();
    blockId = mc_Entity.x;
    vec2 delta = abs(gl_MultiTexCoord0.st - mc_midTexCoord.st);
    validQuad = abs(length(gl_Normal) - 1.0) < 0.001
            && min(delta.s, delta.t) > 0.0001 && max(delta.s, delta.t) < 0.03 ? 1.0 : 0.0;
    vec4 lightClip = shadowProjection * shadowModelView * gbufferModelViewInverse * gl_ModelViewMatrix * gl_Vertex;
    shadowUV = lightClip.xy * 0.5 + 0.5;
}
