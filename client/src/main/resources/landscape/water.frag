varying vec3 world;
varying vec4 tint;
void main() {
    vec3 v = normalize(world-camera);
    vec2 uv = world.xz*vec2(4.0,10.0);
    vec2 drift = vec2(0.7,1.2)*time;
    float a = field(uv+drift)-0.5;
    float b = field(uv*1.83-drift)-0.5;
    vec3 normal = normalize(vec3(a*0.19,1.0,b*0.23));
    vec3 r = reflect(v,normal);
    float fresnel = pow(1.0-clamp(dot(-v,normal),0.0,1.0),3.0);
    vec3 color = mix(tint.rgb*vec3(0.55,0.87,0.94),air(r),0.16+0.64*fresnel);
    float glint = max(dot(r,normalize(sun)),0.0);
    color += vec3(1.0,0.84,0.52)*(pow(glint,650.0)*2.0+pow(glint,55.0)*0.34);
    gl_FragColor = vec4(mix(color,vec3(0.74,0.85,0.89),smoothstep(8.0,43.0,distance(camera,world))),tint.a);
}
