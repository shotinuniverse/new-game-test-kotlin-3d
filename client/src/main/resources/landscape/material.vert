#version 120
uniform mat4 inverseView;
uniform int skinEnabled;
uniform mat4 jointTransform[48];
uniform mat3 jointNormal[48];
attribute vec4 skinJoints;
attribute vec4 skinWeights;
varying vec3 pos, norm, local;
varying vec4 tint;
varying vec2 uv;
void main(){
    vec4 vertex = gl_Vertex;
    vec3 normal = gl_Normal;
    if (skinEnabled != 0) {
        vertex = vec4(0.0);
        normal = vec3(0.0);
        float total = 0.0;
        for (int i=0; i<4; i++) {
            float w = skinWeights[i];
            if (w > 0.0) {
                int j = int(skinJoints[i]);
                vertex += (jointTransform[j] * gl_Vertex) * w;
                normal += (jointNormal[j] * gl_Normal) * w;
                total += w;
            }
        }
        vertex /= total;
        normal = normalize(normal);
    }
    vec4 eye = gl_ModelViewMatrix * vertex;
    gl_Position = gl_ProjectionMatrix * eye;
    pos = (inverseView * eye).xyz;
    norm = mat3(inverseView) * gl_NormalMatrix * normal;
    local = vertex.xyz;
    tint = gl_Color;
    uv = gl_MultiTexCoord0.xy;
}
