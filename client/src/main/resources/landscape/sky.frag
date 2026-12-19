varying vec3 ray;
float cloud(vec2 p) {
    return layers(p+vec2(0.46,-0.27)*field(p*0.4+time*0.045));
}
void main() {
    vec3 v = normalize(ray);
    float d = length(v-normalize(sun));
    vec3 color = air(v);
    color = min(color,vec3(1.0,0.952,0.82)+min(d*3.0,0.25));
    color = mix(color,vec3(1.12,1.08,0.94),1.0-smoothstep(0.031,0.034,d));
    if(v.y > 0.035) {
        vec2 p = v.xz/(v.y+0.04)*2.2 + vec2(17.1-time*0.047,5.4-time*0.013);
        float density = cloud(p);
        float opacity = smoothstep(0.415,0.57,density)*smoothstep(0.04,0.21,v.y);
        float light = clamp(0.56+2.5*(density-cloud(p+sun.xz*0.19))-0.85*(density-0.55),0.0,1.0);
        vec3 vapor = mix(vec3(0.53,0.65,0.8),vec3(1.08,1.04,0.95),light);
        vapor += vec3(0.33,0.25,0.15)*exp(-5.0*d);
        color = mix(color,vapor,opacity*0.96);
    }
    // Two continuous ridgelines sampled on a circle to avoid a seam at north.
    if(v.y < 0.29) {
        vec2 az = normalize(v.xz);
        for(int i=0;i<2;i++) {
            float k = float(i);
            vec2 uv = az*(8.0+4.0*k)+k*37.0;
            float ridge = 0.035+layers(uv)*0.23-k*0.054;
            if(v.y < ridge) {
                float rock = layers(uv*5.0+v.y*vec2(13.0,36.0));
                float snow = smoothstep(0.145,0.162,v.y+0.067*(rock-0.5));
                vec3 face = mix(vec3(0.38,0.53,0.65),vec3(0.22,0.39,0.46),k)+0.22*rock;
                face = mix(face,vec3(0.88,0.92,0.97),snow);
                color = mix(vec3(0.83,0.88,0.87),face,smoothstep(-0.04,0.16,v.y));
                color += vec3(0.27,0.16,0.06)*exp(-3.0*d);
            }
        }
    }
    gl_FragColor = vec4(color,1.0);
}
