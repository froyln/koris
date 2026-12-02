#version 120

uniform sampler2D tex;
uniform int blockEntityId;
varying vec2 atlasUV;

void main() {
    if (blockEntityId != -1) discard;
    if (texture2D(tex, atlasUV).a < 0.1) discard;
    gl_FragColor = vec4(1.0, 0.85, 0.05, 0.5);
}
