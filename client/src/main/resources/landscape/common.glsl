uniform sampler2D lookup;
uniform float time;
uniform vec3 camera;
const vec3 sun = vec3(-0.3636,0.265,-0.8929);
float field(vec2 p) {
    vec2 f = fract(p);
    return texture2D(lookup,(floor(p)+f*f*(3.0-2.0*f)+0.5)/512.0).r;
}
float layers(vec2 p) {
    mat2 twist = mat2(1.64,1.22,-1.22,1.64);
    float f = 0.0;
    float weight = 0.515;
    for(int i=0;i<5;i++) {
        f += weight*field(p);
        p = twist*p+17.2;
        weight *= 0.5;
    }
    return f;
}
vec3 air(vec3 dir) {
    float d = length(dir-normalize(sun));
    vec3 sky = mix(vec3(0.97,0.935,0.82),vec3(0.17,0.52,0.88),1.0-exp(-max(dir.y,0.0)*4.5));
    return sky + vec3(1.0,0.64,0.26)*(0.29*exp(-3.9*d)+0.55*exp(-16.0*d));
}
