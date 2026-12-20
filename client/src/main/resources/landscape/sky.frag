varying vec3 ray;
float cloud(vec2 p) {
    return layers(p+vec2(0.46,-0.27)*field(p*0.4+time*0.045));
}
void main() {
    vec3 v = normalize(ray);
    float d = length(v-normalize(sun));
    vec3 color = air(v);
    // Paired circles and engraved divisions like a brass measuring instrument.
    vec3 axis = normalize(sun);
    vec3 right = normalize(cross(axis,vec3(0.0,1.0,0.0)));
    vec3 up = cross(right,axis);
    if (d < 0.23) {
        float a = atan(dot(v,up),dot(v,right));
        float noise = field(v.xy*290.0);
        float radius = d+0.0015*(noise-0.5);
        vec3 brass = vec3(1.0,0.76,0.39);
        color += brass*(0.35*exp(-radius*12.0)+0.41*exp(-abs(radius-0.049)*65.0))*
            (1.0-smoothstep(0.13,0.23,d));
        color = mix(vec3(1.0,0.956,0.741),color,smoothstep(0.046,0.049,radius));
        vec2 dial = vec2(dot(v,right),dot(v,up));
        float pair = abs(length(vec2(abs(dial.x)-0.027,dial.y))-0.068);
        float scale = pow(max(0.0,cos(48.0*a)),8.0)*exp(-abs(radius-0.11)*190.0);
        color += brass*(0.69*exp(-pair*730.0)+0.47*exp(-abs(radius-0.106)*900.0)+scale*0.55);
    }
    if(v.y > 0.035) {
        vec2 p = v.xz/(v.y+0.04)*2.2 + vec2(17.1-time*0.047,5.4-time*0.013);
        float density = cloud(p);
        float opacity = smoothstep(0.31,0.57,density)*smoothstep(0.025,0.19,v.y);
        float light = clamp(0.56+2.5*(density-cloud(p+sun.xz*0.19))-0.85*(density-0.55),0.0,1.0);
        vec3 vapor = mix(vec3(0.077,0.131,0.15),vec3(0.56,0.61,0.595),light);
        vapor += vec3(0.52,0.33,0.12)*exp(-4.0*d)*light;
        color = mix(color,vapor,opacity*(0.08+0.88*smoothstep(0.055,0.255,d)));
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
    gl_FragColor = vec4(color,1.0);
}
