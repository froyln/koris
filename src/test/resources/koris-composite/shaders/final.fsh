#version 120

uniform sampler2D colortex0;
uniform vec3 korisWorldInputs;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
uniform mat4 gbufferPreviousProjection;
uniform mat4 gbufferPreviousModelView;
uniform vec3 previousCameraPosition;
uniform int frameCounter;
uniform float frameTime;
uniform float frameTimeCounter;
uniform float near;
uniform float far;
uniform float rainStrength;
uniform float sunAngle;
uniform float eyeAltitude;
uniform int worldTime;
uniform int isEyeInWater;
uniform int fogMode;
uniform vec3 fogColor;
uniform vec3 skyColor;
uniform vec3 sunPosition;
uniform vec3 moonPosition;
uniform vec3 upPosition;
uniform vec3 shadowLightPosition;
uniform mat4 gbufferModelViewInverse;
varying vec2 screenUV;

void main() {
    float depth = texture2D(depthtex0, screenUV).r;
    float opaque = texture2D(depthtex1, screenUV).r;
    bool validHistory = frameCounter > 4 && frameTime > 0.0 && frameTimeCounter >= frameTime
            && previousCameraPosition.y > 0.0 && gbufferPreviousProjection[0][0] > 0.0
            && gbufferPreviousModelView[3][3] == 1.0;
    vec4 retained = texture2D(colortex2, screenUV);
    bool validTargets = retained.r > 0.9 && abs(retained.a - 0.25) < 0.01;
    bool worldValid = abs(near - 0.05) < 0.001 && far > 16.0 && rainStrength < 0.05
            && sunAngle >= 0.0 && sunAngle <= 1.0 && eyeAltitude > 0.0
            && worldTime >= 1000 && isEyeInWater == 0 && fogMode > 0
            && fogColor.b > 0.0 && skyColor.b > 0.0;
    vec3 worldUp = (gbufferModelViewInverse * vec4(upPosition, 0.0)).xyz;
    bool celestialValid = length(sunPosition + moonPosition) < 0.01
            && abs(length(sunPosition) - 100.0) < 0.1
            && length(worldUp - vec3(0.0, 100.0, 0.0)) < 0.01
            && abs(dot(shadowLightPosition, sunPosition)) > 9990.0;
    bool propertiesValid = abs(korisWorldInputs.x - 1.0) < 0.01
            && abs(korisWorldInputs.y - 100.0) < 0.01
            && korisWorldInputs.z > 1.0;
    gl_FragColor = propertiesValid && celestialValid && worldValid && validTargets && validHistory && depth > 0.5 && depth < 0.999 && abs(depth - opaque) < 0.0001
            ? texture2D(colortex0, screenUV) : vec4(0.0, 0.2, 1.0, 1.0);
}
