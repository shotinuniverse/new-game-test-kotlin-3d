uniform sampler2D lookup;
uniform float time;
uniform vec3 camera;
uniform vec3 sun;
uniform vec3 moonDir;
uniform float moonPhase;
uniform float moonIllumination;
uniform float moonVisible;
uniform float daylight;
uniform float cloudCover;
uniform float rainAmount;
uniform float sunVisibility;
uniform vec2 windVector;
uniform float wetness;
uniform float puddle;
uniform vec2 cloudOffset;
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
    float day = clamp(daylight,0.0,1.0);
    vec3 horizon = mix(vec3(0.035,0.050,0.090),vec3(0.705,0.745,0.790),day);
    vec3 zenith = mix(vec3(0.006,0.012,0.032),vec3(0.095,0.300,0.545),day);
    float twilight = smoothstep(-0.30,-0.02,sun.y)*(1.0-smoothstep(0.02,0.34,sun.y));
    float twilightAmount = twilight*0.46*mix(0.25,1.0,sunVisibility);
    horizon = mix(horizon,vec3(0.66,0.36,0.23),twilightAmount);
    zenith = mix(zenith,vec3(0.11,0.12,0.24),twilightAmount*0.78);
    vec3 sky = mix(horizon,zenith,1.0-exp(-max(dir.y,0.0)*4.6));
    float warm = smoothstep(-0.05,0.05,sun.y)*day*sunVisibility;
    return sky + vec3(0.93,0.57,0.25)*(0.31*exp(-3.3*d)+0.32*exp(-13.0*d))*warm;
}
