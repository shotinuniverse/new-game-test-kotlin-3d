uniform sampler2D lookup;
uniform float time;
uniform vec3 camera;
uniform float daylight;
uniform vec3 sunDir;
uniform vec3 moonDir;
uniform float moonPhase;
uniform float windAmount;
uniform float rainAmount;
uniform float cloudiness;
uniform vec2 cloudDrift;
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
// How much direct sunlight reaches the ground. A growing cloud deck wraps the disc and its
// warm halo well before the first drops; solid rain overcast is completely opaque to it.
float sunVisibility() {
    vec3 s = normalize(sunDir);
    float aboveHorizon = smoothstep(-0.02, 0.14, s.y);
    float notCloudy = 1.0 - smoothstep(0.45, 0.82, cloudiness);
    float notRaining = 1.0 - smoothstep(0.05, 0.38, rainAmount);
    return aboveHorizon * notCloudy * notRaining;
}
vec3 air(vec3 dir) {
    vec3 sun = normalize(sunDir);
    float d = length(dir-sun);
    float up = clamp(dir.y, 0.0, 1.0);
    float day = smoothstep(0.05, 0.72, daylight);
    float horizon = exp(-up*3.8);
    // The clear-noon dome stays blue overhead (never a night-like teal at the zenith), while
    // the low horizon is allowed to be pale and bright.
    vec3 daySky = mix(vec3(0.17,0.39,0.67),vec3(0.69,0.79,0.83),horizon);
    vec3 nightSky = mix(vec3(0.010,0.022,0.050),vec3(0.036,0.060,0.100),horizon);
    vec3 sky = mix(nightSky,daySky,day);
    // Low warm glow only around dawn and dusk, never at noon.
    float twilight = smoothstep(0.03,0.30,daylight)*(1.0-smoothstep(0.30,0.82,daylight));
    float low = pow(horizon,1.4)*(0.22+0.78*exp(-1.9*d));
    sky = mix(sky,vec3(0.78,0.40,0.18),twilight*low*0.72);
    // Scattering around a visible sun. Cloud and rain extinguish this term completely, so
    // an overcast noon is bright grey-blue rather than a moonlit night with a glowing disc.
    float clear = sunVisibility();
    float scatter = 0.24*exp(-3.1*d)+0.26*exp(-11.0*d);
    vec3 scatterTint = mix(vec3(1.0,0.62,0.26),vec3(1.0,0.90,0.72),day);
    sky += scatterTint*scatter*clear*(0.45+0.55*day);
    // A thick overcast reflects plenty of daylight, so only mute the dome instead of
    // darkening it to night.
    float covered = smoothstep(0.56,1.0,max(cloudiness,rainAmount));
    vec3 overcast = mix(vec3(0.055,0.080,0.120),vec3(0.47,0.55,0.62),day);
    sky = mix(sky,overcast,covered*0.42);
    return sky;
}
