#version 120
varying vec2 uv;
uniform sampler2D texture;
void main() {
    gl_FragColor = vec4(0.8, 0.0, 0.0, texture2D(texture, uv).a);
}
