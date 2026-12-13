#version 430 compatibility
layout(triangles) in;
layout(triangle_strip, max_vertices=3) out;
out vec3 marker;
void main() {
    for (int i = 0; i < 3; i++) {
        marker = vec3(0, 0, 1);
        gl_Position = gl_in[i].gl_Position;
        EmitVertex();
    }
    EndPrimitive();
}
