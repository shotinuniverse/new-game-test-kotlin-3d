in vec3 ray;
out vec4 fragColor;
float cloud(vec2 p) {
    return layers(p+vec2(0.46,-0.27)*field(p*0.4+time*0.045));
}
float starHash(vec3 p) {
    return fract(sin(dot(p,vec3(127.1,311.7,74.7)))*43758.5453);
}
float stars(vec3 dir) {
    vec3 p = dir*175.0;
    vec3 c = floor(p);
    float h = starHash(c);
    if (h < 0.991) return 0.0;
    float h2 = starHash(c+vec3(17.3,5.1,9.7));
    vec3 jitter = vec3(h2-0.5,fract(h2*11.7)-0.5,fract(h2*31.3)-0.5)*0.7;
    float d = length(fract(p)-0.5-jitter);
    float twinkle = 0.72+0.28*sin(time*(1.6+h2*3.5)+h*43.0);
    return exp(-d*d*38.0)*(0.38+0.62*h2)*twinkle;
}
void main() {
    vec3 v = normalize(ray);
    vec3 sunDir = normalize(sun);
    vec3 moonD = normalize(moonDir);
    float d = length(v-sunDir);
    vec3 color = air(v);
    // Stars live on the world sky, show only in a clear night and fade with dawn/clouds.
    float nightForStars = 1.0-smoothstep(0.02,0.30,daylight);
    float starMask = nightForStars*(1.0-smoothstep(0.15,0.50,cloudCover));
    color += vec3(0.80,0.86,1.0)*stars(v)*starMask*1.8;
    // The far skyline is a fixed world backdrop. Only the light on it depends on the sun;
    // the sun and moon themselves are drawn from world-space uniform directions.
    vec3 axis = normalize(vec3(-0.3636,0.225,-0.8929));
    vec3 right = normalize(cross(axis,vec3(0.0,1.0,0.0)));
    vec3 up = cross(right,axis);

    // --- sun: a real world-space celestial body, never part of the painted backdrop.
    float sunArc = acos(clamp(dot(v,sunDir),-1.0,1.0));
    float sunMask = smoothstep(-0.035,0.04,sun.y)*sunVisibility;
    float sunColorMix = smoothstep(0.0,0.32,sun.y);
    vec3 sunTint = mix(vec3(1.0,0.56,0.24),vec3(1.0,0.95,0.80),sunColorMix);
    color += sunTint*(0.32*exp(-sunArc*10.0)+0.55*exp(-sunArc*42.0))*sunMask;
    float sunDisc = 1.0-smoothstep(0.026,0.031,sunArc);
    color = mix(color,sunTint*1.55,sunDisc*sunMask);

    // --- moon: same ecliptic, phase-shaded sphere reconstructed from the disc normal.
    if (moonVisible > 0.5 && sunVisibility > 0.02) {
        vec3 mx = normalize(cross(vec3(0.0,1.0,0.0),moonD));
        vec3 my = normalize(cross(moonD,mx));
        float mArc = acos(clamp(dot(v,moonD),-1.0,1.0));
        float mr = 0.036;
        if (mArc < mr) {
            float q = mArc/mr;
            float qx = dot(v,mx)/mr;
            float qy = dot(v,my)/mr;
            float nz = sqrt(max(0.0,1.0-qx*qx-qy*qy));
            vec3 n = normalize(mx*qx+my*qy-moonD*nz);
            float lit = smoothstep(-0.04,0.10,dot(n,sunDir));
            float edge = 1.0-smoothstep(0.88,1.0,q);
            vec3 dark = vec3(0.055,0.070,0.11);
            vec3 bright = vec3(0.79,0.84,0.93)*(0.80+0.20*nz);
            color = mix(color,mix(dark,bright,lit),edge*sunVisibility);
        }
        color += vec3(0.36,0.43,0.58)*0.10*exp(-mArc*18.0)*sunVisibility;
    }

    // --- weather clouds: cloudCover controls how much of the sky and sun they hide.
    if(v.y > 0.035 && cloudCover > 0.001) {
        vec2 p = v.xz/(v.y+0.04)*2.2 + vec2(17.1,5.4) - cloudOffset;
        // Two scales of noise give fluffy edges instead of muddy low-resolution stains.
        float detail = field(p*3.1+vec2(0.0,time*0.027));
        float density = cloud(p)+0.16*(detail-0.5);
        float edge = smoothstep(0.0,0.08,cloudCover);
        float threshold = mix(0.68,0.22,cloudCover);
        float opacity = smoothstep(threshold,threshold+0.20,density)*smoothstep(0.025,0.19,v.y)*edge;
        // Compare density with the cloud shifted towards the sun: sun-facing tops are
        // pearl-white while the shaded underside stays a soft blue-grey, never charcoal.
        vec2 probe = p+sun.xz*0.24;
        float probeDensity = cloud(probe)+0.16*(field(probe*3.1+vec2(0.0,time*0.027))-0.5);
        float light = clamp(0.58+2.0*(density-probeDensity)+0.30*(v.y-0.25),0.0,1.0);
        vec3 dayVapor = mix(vec3(0.44,0.50,0.57),vec3(0.94,0.95,0.94),light);
        dayVapor += vec3(0.34,0.24,0.10)*exp(-4.5*d)*light*sunVisibility;
        vec3 vapor = mix(vec3(0.026,0.038,0.058),dayVapor,clamp(daylight,0.0,1.0));
        vapor = mix(vapor,vapor*vec3(0.72,0.77,0.82),smoothstep(0.45,1.0,cloudCover)*0.72);
        vapor = mix(vapor,vapor*vec3(0.77,0.82,0.89),rainAmount);
        color = mix(color,vapor,clamp(opacity,0.0,1.0));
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
                vec3 face = mix(vec3(0.16,0.17,0.235),vec3(0.07,0.095,0.143),k)+0.135*rock;
                face = mix(face,vec3(0.49,0.455,0.45),snow);
                color = mix(vec3(0.465,0.427,0.43),face,smoothstep(-0.04,0.16,v.y));
                color += vec3(0.35,0.15,0.052)*exp(-4.0*d);
            }
        }
    }
    // Copper academy dome, colonnades and smoking brick works along the ridge.
    if (dot(v,axis)>0.43 && v.y<0.55) {
        vec2 p = vec2(dot(normalize(v.xz),right.xz),v.y);
        float x = abs(p.x+0.325);
        float roof = 0.131 + 0.024*field(vec2(floor(p.x*37.0),2.0));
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
                color = mix(color,vec3(0.105,0.125,0.124),plume*eddy*
                    (1.0-smoothstep(0.0,0.36,t))*smoothstep(-0.025,0.0,dx));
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
            vec3 smog = vec3(0.337,0.409,0.409)+vec3(0.17,0.104,0.035)*exp(-4.0*d);
            stone = mix(smog,stone,smoothstep(0.012,0.249,p.y));
            color = mix(color,stone,smoothstep(0.445,0.64,dot(v,axis)));
        }
    }
    float soot = 1.0-smoothstep(13.0,29.0,length((camera.xz-vec2(0.0,37.0))*vec2(0.85,1.0)));
    color = mix(color,vec3(dot(color,vec3(0.3,0.6,0.1))),0.42*soot);
    color *= mix(vec3(1.0),vec3(0.57,0.57,0.63),soot);
    fragColor = vec4(color,1.0);
}
