#version 120
varying vec2 uv;
uniform sampler2D colortex0;
uniform sampler2D colortex2;

void main() {
    vec4 beam = texture2D(colortex2, uv);
    gl_FragColor = beam.a > 0.5 ? beam : texture2D(colortex0, uv);
}
