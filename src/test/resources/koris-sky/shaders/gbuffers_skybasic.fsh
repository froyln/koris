#version 120
uniform vec3 skyColor;
void main() {
    gl_FragColor = vec4(0.0, 0.7, skyColor.b * 0.4, 1.0);
}
