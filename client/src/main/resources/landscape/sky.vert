varying vec3 ray;
void main() {
    gl_Position = gl_Vertex;
    vec3 view = vec3(gl_Vertex.x/gl_ProjectionMatrix[0][0],gl_Vertex.y/gl_ProjectionMatrix[1][1],-1.0);
    ray = view * mat3(gl_ModelViewMatrix);
}
