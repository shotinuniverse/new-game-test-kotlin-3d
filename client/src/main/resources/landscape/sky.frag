varying vec3 ray;
float cloud(vec2 p) {
    return layers(p+vec2(0.46,-0.27)*field(p*0.4+time*0.045));
}
// Slow ambient drift for test frames and Wind-driven advection accumulated by WeatherCycle.
// Wind is never multiplied by absolute time here: a gust changes the speed of the clouds that
// are already in the sky instead of jumping to another point of the noise field.
vec2 cloudUv(vec2 p) {
    return p*2.2 + vec2(17.1,5.4) - time*vec2(0.047,0.013) - cloudDrift;
}
void main() {
    vec3 v = normalize(ray);
    vec3 sunAxis = normalize(sunDir);
    float d = length(v-sunAxis);
    vec3 color = air(v);
    float day = smoothstep(0.055,0.78,daylight);
    float sunClear = sunVisibility();

    float density = 0.0;
    float cover = 0.0;
    if(v.y > 0.035) {
        density = cloud(cloudUv(v.xz/(v.y+0.04)));
        float lo = mix(0.66,0.23,cloudiness);
        cover = smoothstep(lo,lo+0.25,density)*smoothstep(0.025,0.19,v.y);
        cover *= smoothstep(0.0,0.32,cloudiness);
        cover *= mix(0.88,1.0,smoothstep(0.25,0.95,cloudiness));
        // As the deck thickens its gaps close, until a rainy sky is completely overcast.
        cover = max(cover,smoothstep(0.72,0.99,cloudiness));
    }
    // Sample the same cloud field where the sun sits; the procedural deck itself wraps the
    // disc. This attenuation also removes the remaining halo through thinner gaps.
    float localSunCover = 0.0;
    if(sunAxis.y > 0.035) {
        float sd = cloud(cloudUv(sunAxis.xz/(sunAxis.y+0.04)));
        float slo = mix(0.66,0.23,cloudiness);
        localSunCover = smoothstep(slo,slo+0.25,sd)*smoothstep(0.025,0.19,sunAxis.y);
        localSunCover *= smoothstep(0.0,0.32,cloudiness);
        localSunCover *= mix(0.88,1.0,smoothstep(0.25,0.95,cloudiness));
        localSunCover = max(localSunCover,smoothstep(0.72,0.99,cloudiness));
    }
    float sunVis = sunClear*(1.0-0.94*localSunCover);
    float sunDisc = smoothstep(0.01,0.40,daylight)*sunVis;

    // Natural solar disc with limb darkening and a soft atmospheric halo. The halo has no
    // angular cutoff: an exp() tail fades smoothly instead of drawing a second ring in the sky.
    float disc = smoothstep(0.030,0.022,d);
    float limb = 1.0-0.30*smoothstep(0.0,0.028,d);
    color += vec3(1.0,0.84,0.59)*sunDisc*
        (disc*limb*4.4+0.34*exp(-d*19.0)+0.075*exp(-d*4.8));

    // Moon with a real terminator: phase 0 = new, 0.25/0.75 = half crescents,
    // 0.5 = full. The terminator is the projected ellipse x = cos(2πphase)·√(1-y²).
    vec3 mAxis = normalize(moonDir);
    float md = length(v-mAxis);
    float moonUp = smoothstep(-0.02,0.08,mAxis.y);
    float moonClear = (1.0-smoothstep(0.58,0.95,cloudiness))*(1.0-smoothstep(0.25,0.75,rainAmount));
    float moonVis = mix(1.0,0.12,smoothstep(0.2,0.9,daylight))*moonClear;
    if(md < 0.09 && moonUp > 0.001) {
        vec3 mRight = normalize(cross(mAxis,vec3(0.0,1.0,0.0)));
        vec3 mUp = cross(mRight,mAxis);
        vec2 q = vec2(dot(v-mAxis,mRight),dot(v-mAxis,mUp))/0.029;
        float r2 = dot(q,q);
        float disk = 1.0-smoothstep(0.90,1.0,r2);
        float cosA = cos(moonPhase*6.2831853);
        float term = sqrt(max(0.0,1.0-q.y*q.y))*cosA;
        float lit = moonPhase <= 0.5
            ? smoothstep(term-0.05,term+0.05,q.x)
            : 1.0-smoothstep(term-0.05,term+0.05,q.x);
        float maria = field(q*4.0+vec2(2.3,1.1));
        vec3 rock = mix(vec3(0.58,0.63,0.72),vec3(0.93,0.95,1.0),0.55+0.45*maria);
        float glow = exp(-md*24.0)*0.15+exp(-md*8.0)*0.030;
        color += rock*lit*disk*1.75*moonUp*moonVis;
        color += rock*(1.0-lit)*disk*0.035*moonUp*moonVis;
        color += vec3(0.56,0.68,0.90)*glow*moonUp*moonVis;
    }

    if(v.y > 0.035) {
        vec2 uv = cloudUv(v.xz/(v.y+0.04));
        float light = clamp(0.52+2.6*(density-cloud(uv+sunAxis.xz*0.19))-0.75*(density-0.55),0.0,1.0);
        light *= mix(1.0,0.68,smoothstep(0.4,1.0,cloudiness));
        vec3 shade = mix(vec3(0.030,0.043,0.070),vec3(0.225,0.29,0.38),day);
        vec3 lit = mix(vec3(0.27,0.34,0.44),vec3(0.86,0.915,0.94),day);
        shade = mix(shade,shade*vec3(0.72,0.76,0.83),smoothstep(0.15,0.9,rainAmount));
        lit = mix(lit,lit*vec3(0.66,0.71,0.79),smoothstep(0.15,0.9,rainAmount));
        vec3 vapor = mix(shade,lit,light);
        // A thick deck scatters more uniformly, flattening its cold underbelly.
        float grey = dot(vapor,vec3(0.25,0.55,0.2));
        vapor = mix(vapor,grey*vec3(0.92,0.97,1.04),0.35*smoothstep(0.65,1.0,cloudiness));
        vapor += vec3(0.58,0.36,0.14)*exp(-4.0*d)*light*sunVis*(0.30+0.70*day);
        color = mix(color,vapor,cover);
    }

    // Two continuous ridgelines sampled on a circle to avoid a seam at north. They are fixed
    // in world azimuth and do not follow the sun.
    if(v.y < 0.29) {
        vec2 az = normalize(v.xz);
        for(int i=0;i<2;i++) {
            float k = float(i);
            vec2 uv = az*(8.0+4.0*k)+k*37.0;
            float ridge = 0.035+layers(uv)*0.23-k*0.054;
            if(v.y < ridge) {
                float rock = layers(uv*5.0+v.y*vec2(13.0,36.0));
                float snow = smoothstep(0.145,0.162,v.y+0.067*(rock-0.5));
                vec3 faceDay = mix(vec3(0.28,0.33,0.41),vec3(0.16,0.21,0.30),k)+0.15*rock;
                vec3 faceNight = mix(vec3(0.075,0.085,0.13),vec3(0.035,0.045,0.075),k)+0.05*rock;
                vec3 face = mix(faceNight,faceDay,day);
                vec3 snowColor = mix(vec3(0.26,0.29,0.36),vec3(0.69,0.72,0.76),day);
                face = mix(face,snowColor,snow);
                color = mix(mix(vec3(0.055,0.075,0.12),vec3(0.54,0.63,0.70),day),face,
                    smoothstep(-0.04,0.16,v.y));
                color += vec3(0.35,0.15,0.052)*exp(-4.0*d)*sunClear*day;
            }
        }
    }

    // The distant academy and brick works are painted on a fixed world azimuth. The old
    // code built this basis from sunDir, which made whole streets slide across the horizon
    // whenever the sun moved. Now only their lighting reacts to the sun.
    vec3 skyAxis = normalize(vec3(-0.38,0.0,-0.925));
    vec3 skyRight = normalize(cross(skyAxis,vec3(0.0,1.0,0.0)));
    if(dot(v,skyAxis) > 0.43 && v.y < 0.55) {
        vec2 p = vec2(dot(normalize(v.xz),skyRight.xz),v.y);
        float x = abs(p.x+0.325);
        float roof = 0.131+0.024*field(vec2(floor(p.x*37.0),2.0));
        float wing = abs(x-0.115);
        if(x<0.183) roof = 0.188+max(0.0,0.027-wing*0.5);
        if(x<0.078) roof = 0.23;
        float dome = length(vec2(x,(p.y-0.232)*0.88));
        if(x<0.066) roof = max(roof,0.232+sqrt(max(0.0,0.066*0.066-x*x))/0.88);
        if(x<0.013) roof = 0.328-x*0.64;
        if(x<0.002) roof = 0.353;
        float facade = roof;
        for(int i=0;i<4;i++) {
            float j = float(i);
            float chimney = (i<2 ? -0.67 : 0.211)+0.092*j;
            float top = 0.242+0.046*sin(3.8*j+0.4);
            float dx = p.x-chimney;
            float rise = p.y-top;
            if(abs(dx)<0.009+max(0.0,-rise)*0.033+(abs(rise+0.007)<0.004?0.003:0.0))
                roof=max(roof,top);
            if(dx > -0.025 && dx<0.37 && rise > -0.032) {
                float t = max(0.0,dx);
                float eddy = layers(vec2(dx*17.0-time*0.33,rise*28.0-time*0.085));
                float trail = rise-0.154*sqrt(t)-0.035*(eddy-0.48);
                float plume = 1.0-smoothstep(0.0,0.014+t*0.24,abs(trail));
                color = mix(color,mix(vec3(0.06,0.075,0.095),vec3(0.16,0.18,0.20),day),
                    plume*eddy*(1.0-smoothstep(0.0,0.36,t))*smoothstep(-0.025,0.0,dx));
            }
        }
        if(p.y<roof) {
            float column = fract(x*61.0);
            vec3 stone = vec3(0.129,0.158,0.17)+0.055*field(p*240.0);
            if (p.y>facade) {
                stone *= 0.68+0.22*step(0.78,fract(p.y*102.0));
            }
            if (x<0.183 && p.y<0.231) {
                stone += 0.074*step(0.74,column);
                if(abs(p.y-0.187)<0.003 || abs(p.y-0.227)<0.003) stone*=0.54;
            }
            if(x<0.066 && p.y>0.23 && dome<0.066) {
                float rib = fract(atan(x,p.y-0.232)*5.1);
                stone = vec3(0.085,0.254,0.239)*(0.61+0.47*step(-0.325,p.x)+0.28*rib);
                if(rib<0.12 || dome>0.063) stone *= 0.59;
            } else if (column<0.36 && p.y<facade-0.012 && p.y<0.225 &&
                       abs(fract(p.y*42.0)-0.55)<0.22) {
                stone += vec3(0.92,0.5,0.17)*field(floor(p*vec2(61.0,42.0)));
            }
            vec3 smog = mix(vec3(0.13,0.16,0.21),vec3(0.43,0.49,0.53),day)
                +vec3(0.17,0.104,0.035)*exp(-4.0*d)*sunClear*day;
            stone = mix(smog,stone* mix(vec3(0.72,0.80,0.95),vec3(1.22,1.12,0.96),day),
                smoothstep(0.012,0.249,p.y));
            color = mix(color,stone,smoothstep(0.445,0.64,dot(v,skyAxis)));
        }
    }
    float soot = 1.0-smoothstep(13.0,29.0,length((camera.xz-vec2(0.0,37.0))*vec2(0.85,1.0)));
    color = mix(color,vec3(dot(color,vec3(0.3,0.6,0.1))),0.42*soot);
    color *= mix(vec3(1.0),vec3(0.57,0.57,0.63),soot);
    gl_FragColor = vec4(color,1.0);
}
