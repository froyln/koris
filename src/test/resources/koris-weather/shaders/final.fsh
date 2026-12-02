#version 120
varying vec2 uv;
uniform sampler2D colortex0;
uniform sampler2D colortex2;

void main() {
    vec4 particle = texture2D(colortex2, uv);
    gl_FragColor = particle.a > 0.5 ? particle : texture2D(colortex0, uv);
}
