#version 120
void main() {
    gl_Position = ftransform();
    gl_Position.z = 0.0;
}
