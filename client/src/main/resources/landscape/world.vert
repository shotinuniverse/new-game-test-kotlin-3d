uniform float time;
uniform vec3 camera;
uniform vec2 windVector;
varying vec3 world;
varying vec4 tint;
varying float material;
varying vec2 leaf;
void main() {
    leaf = gl_MultiTexCoord0.zw;
    world = gl_Vertex.xyz;
    material = gl_MultiTexCoord0.x;
    float flex = gl_MultiTexCoord0.y;
    if (material == 3.0) {
        float fade = smoothstep(15.0,23.0,distance(world.xz,camera.xz));
        world.y -= fade*flex*6.2;
        flex *= 1.0-fade;
    }
    if(flex > 0.0) {
        float gust = sin(world.x*1.6+world.z*0.75-time*2.3);
        float ripple = sin(world.z*3.6+world.x*2.6-time*4.7);
        world.xz += flex*(vec2(0.42*(gust+0.25*ripple),0.16*ripple)+windVector*(0.72+0.28*gust));
    }
    tint = gl_Color;
    gl_Position = gl_ModelViewProjectionMatrix * vec4(world,1.0);
}
