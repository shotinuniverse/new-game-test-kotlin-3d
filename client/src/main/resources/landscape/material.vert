#version 120
uniform mat4 inverseView;
varying vec3 pos, norm, local;
varying vec4 tint;
varying vec2 uv;
void main(){
    vec4 eye = gl_ModelViewMatrix * gl_Vertex;
    gl_Position = gl_ProjectionMatrix * eye;
    pos = (inverseView * eye).xyz;
    norm = mat3(inverseView) * gl_NormalMatrix * gl_Normal;
    local = gl_Vertex.xyz;
    tint = gl_Color;
    uv = gl_MultiTexCoord0.xy;
}
