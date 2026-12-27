in vec3 world;
in vec4 tint;
out vec4 fragColor;
void main() {
    vec3 v = normalize(world-camera);
    vec2 uv = world.xz*vec2(4.0,10.0);
    vec2 drift = vec2(0.7,1.2)*time;
    float a = field(uv+drift)-0.5;
    float b = field(uv*1.83-drift)-0.5;
    vec3 normal = normalize(vec3(a*0.19,1.0,b*0.23));
    vec3 r = reflect(v,normal);
    float fresnel = pow(1.0-clamp(dot(-v,normal),0.0,1.0),3.0);
    vec3 depth = vec3(0.016,0.089,0.101)+tint.rgb*vec3(0.13,0.242,0.217);
    vec3 color = mix(depth,air(r),0.11+0.46*fresnel);
    float glint = max(dot(r,normalize(sun)),0.0);
    float ring = abs(length(r-normalize(sun))-0.047);
    float sunGlint = smoothstep(-0.04,0.05,sun.y);
    color += vec3(1.0,0.748,0.329)*(0.83*exp(-ring*110.0)+pow(glint,68.0)*0.23)*sunGlint;
    fragColor = vec4(mix(color,vec3(0.365,0.457,0.462),smoothstep(8.0,43.0,distance(camera,world))),tint.a);
}
