varying vec3 world;
varying vec4 tint;
void main() {
    vec3 ray = normalize(world-camera);
    vec2 p = world.xz;
    vec2 drift = vec2(0.55,0.92)*time;
    // Three scales of capillary ripples give a broken, physically-plausible normal.
    float a = field(p*vec2(2.4,4.8)+drift)-0.5;
    float b = field(p*vec2(5.7,9.3)-drift*0.73)-0.5;
    float c = field(p*vec2(14.0,19.0)+drift*1.4)-0.5;
    vec3 n = normalize(vec3(a*0.24+c*0.09,1.0,b*0.32+c*0.10));
    float cosTheta = clamp(dot(-ray,n),0.0,1.0);
    float fresnel = 0.02 + 0.98*pow(1.0-cosTheta,5.0);
    vec3 r = reflect(ray,n);
    float day = smoothstep(0.06,0.82,daylight);
    vec3 deep = (vec3(0.009,0.035,0.041) + tint.rgb*vec3(0.035,0.070,0.062))
        *mix(0.55,1.0,day);
    vec3 color = mix(deep,air(r),clamp(0.06+0.90*fresnel,0.0,1.0));
    vec3 L = normalize(sunDir);
    vec3 h = normalize(L-ray);
    float spec = pow(max(dot(n,h),0.0),220.0);
    color += vec3(1.0,0.77,0.48)*spec*2.1*sunVisibility();
    // Subtle wind streaks / foam from the stored vertex alpha break the mirror surface.
    color += vec3(0.09,0.11,0.12)*pow(max(dot(r,L),0.0),22.0)*(0.25+0.35*tint.a);
    float dist = distance(camera,world);
    vec3 haze = mix(vec3(0.055,0.075,0.12),vec3(0.39,0.49,0.56),day);
    color = mix(color,haze,smoothstep(9.0,48.0,dist)*0.72);
    gl_FragColor = vec4(color,tint.a);
}
