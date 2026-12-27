
uniform vec2 street[4];
in vec3 world;
in vec4 tint;
in float material;
in vec2 leaf;
out vec4 fragColor;
void main() {
    vec2 p = world.xz;
    vec3 delta = world-camera;
    float dist = length(delta);
    vec3 color = tint.rgb;
    float sunlit = smoothstep(0.26,0.72,field(p*0.098-vec2(0.019,0.005)*time));
    if (material < 0.5) {
        float patches = field(p*1.05);
        float grit = layers(p*10.0);
        float grain = field(p*94.0);
        float detail = 1.0-smoothstep(6.0,24.0,dist);
        float soil = smoothstep(0.57,0.82,patches*0.46+grit*0.54);
        // Scrub, exposed shale and ash collecting on the high edges of worn stones.
        float seams = abs(field(p*3.7+grit*0.45)-0.5);
        float shale = smoothstep(0.43,0.67,field(p*0.49)*0.63+grit*0.37);
        vec3 slab = mix(vec3(0.10,0.087,0.10),vec3(0.39,0.37,0.36),grit);
        slab *= 0.61+0.39*smoothstep(0.0,0.056,seams);
        slab += vec3(0.09,0.072,0.05)*exp(-abs(seams-0.062)*100.0);
        color = mix(color,slab,shale*0.82);
        color = mix(color,vec3(0.34,0.205,0.137),soil*0.73*smoothstep(-0.24,0.0,world.y));
        color *= 0.96+0.33*(patches-0.5)+detail*((grit-0.5)*0.97+(grain-0.5)*0.32);
        // Staggered granite paving. Worn corners collect soot and rain in the joints.
        float paving = (1.0-smoothstep(0.93,1.28,leaf.x+0.29*(patches-0.5))) *
            smoothstep(-0.08,0.0,world.y);
        if (paving>0.0) {
            vec2 uv = (abs(p.x)<1.22 ? p : p.yx)*vec2(2.35,4.7) + 0.043*(grit-0.5);
            uv.x += 0.5*mod(floor(uv.y),2.0);
            vec2 edge = abs(fract(uv)-0.5);
            float joint = length(max(edge-vec2(0.399,0.32),vec2(0.0))*vec2(2.0,1.0));
            float stone = field(floor(uv));
            vec3 granite = mix(vec3(0.115,0.143,0.153),vec3(0.43,0.443,0.405),stone);
            granite += 0.095*exp(-abs(joint-0.132)*48.0);
            granite *= 1.0-0.58*smoothstep(0.136,0.195,joint+0.078*(grain-0.5));
            float rain = smoothstep(0.43,0.72,patches+0.14*grit);
            float sheen = pow(max(0.0,dot(normalize(delta.xz+vec2(0.0001)),normalize(sun.xz))),12.0);
            granite += rain*sheen*vec3(0.32,0.26,0.143)*(0.34+grit);
            color = mix(color,granite*(0.72+0.51*grit),paving);
        }
        vec3 slope = normalize(cross(dFdx(world),dFdy(world)));
        color *= 0.89+0.26*max(0.0,dot(slope,normalize(sun)));
    } else if(material < 1.5) {
        float edge = 0.62*(1.0-leaf.x*leaf.x)*(1.0-0.18*leaf.x);
        float ribs = abs(fract(leaf.x*4.7-abs(leaf.y)*2.2)-0.5);
        if(abs(leaf.y) > edge*(0.94+0.12*ribs)) discard;
        color *= 0.95+0.18*exp(-42.0*abs(leaf.y))+0.09*exp(-19.0*ribs);
    } else if(material < 2.5) {
        float bark = field(vec2((world.x+world.z)*47.0,world.y*3.7));
        color *= vec3(0.57,0.64,0.83)*(0.52+0.8*bark);
    } else if(material > 4.5) {
        float branch = field(vec2(leaf.y*24.0,leaf.x*3.0+world.z));
        if(abs(leaf.x) > (1.0-leaf.y)*(0.38+0.65*branch)) discard;
        color = vec3(0.071,0.092,0.121)*(0.74+0.48*branch);
    } else if (material > 3.5) {
        color *= vec3(0.59,0.53,0.79);
    } else {
        float dry = field(p*0.81);
        color = mix(vec3(0.105,0.193,0.155),vec3(0.52,0.355,0.208),dry)*tint.g*1.48;
    }
    if (material < 0.5 || (material > 2.5 && material < 3.5)) {
        float shade = texture(lookup,p/160.0+0.5).g;
        float flecks = field(p*7.0+0.16*sin(time*1.8+p.y));
        color *= mix(vec3(1.0),vec3(0.36,0.51,0.62),shade*(0.65+0.4*flecks));
    }
    color *= mix(vec3(0.59,0.68,0.81),vec3(1.03,0.85,0.71),sunlit);
    // Rain darkens and polishes the ground; once sufficiently soaked, low patches
    // fill with still water that mirrors the current sky and sun.
    float damp = clamp(wetness,0.0,1.0);
    if (material < 0.5) {
        color *= 1.0-0.28*damp;
        vec3 viewDir = normalize(world-camera);
        vec3 up = vec3(0.0,1.0,0.0);
        vec3 halfDir = normalize(-viewDir+normalize(sun));
        float gloss = pow(max(0.0,dot(up,halfDir)),48.0)*damp*sunVisibility;
        color += vec3(0.36,0.40,0.44)*gloss*0.42;
        float patchMask = smoothstep(0.48,0.70,field(p*0.31)+0.17*field(p*1.7));
        float pm = clamp(puddle,0.0,1.0)*patchMask;
        if (pm > 0.002) {
            vec2 ripple=vec2(sin(p.x*29.0+time*9.0),cos(p.y*23.0-time*7.0));
            vec3 waterNormal=normalize(up+vec3(ripple.x,0.0,ripple.y)*rainAmount*0.042);
            vec3 reflected = air(reflect(viewDir,waterNormal))*1.25*0.78+vec3(0.06,0.075,0.085);
            reflected += vec3(0.92,0.56,0.25)*0.16*pow(max(0.0,dot(reflect(viewDir,up),normalize(sun))),24.0)*sunVisibility;
            color = mix(color,reflected,pm*0.72);
        }
    }
    color*=1.0-0.44*sunShade(world);
    vec2 barnDist=abs(p-vec2(16.0,15.6))-vec2(2.3,4.1);
    float shelter=1.0-smoothstep(-0.45,0.25,max(barnDist.x,barnDist.y));
    color*=1.0-0.32*shelter;
    vec2 lamp=p-vec2(14.25,15.6);
    color+=vec3(0.45,0.215,0.07)*(0.26+1.0-daylight)/(1.0+dot(lamp,lamp));
    float night=1.0-smoothstep(0.16,0.72,daylight);
    if (night>0.0 && material<0.5) {
        vec3 towardEye=normalize(camera-world);
        for(int i=0;i<4;i++) {
            vec2 offset=street[i]-p;
            float attenuation=max(0.0,1.0-dot(offset,offset)/30.0);
            vec3 ray=normalize(vec3(offset.x,2.75,offset.y));
            float glint=pow(max(0.0,dot(reflect(-ray,vec3(0.0,1.0,0.0)),towardEye)),32.0);
            color+=vec3(0.86,0.49,0.21)*night*attenuation*attenuation*(0.29+wetness*glint);
        }
    }
    float haze = smoothstep(3.0,mix(52.0,32.0,rainAmount),dist);
    float lowFog = (1.0-smoothstep(0.0,3.6,world.y))*smoothstep(5.0,21.0,dist);
    haze += (1.0-haze)*lowFog*(0.18+0.38*field(p*0.13-time*0.009));
    vec3 mist = vec3(0.32,0.425,0.435)+vec3(0.261,0.147,0.047)*pow(max(0.0,dot(normalize(delta),sun)),5.0);
    float soot = 1.0-smoothstep(13.0,29.0,length((camera.xz-vec2(0.0,37.0))*vec2(0.85,1.0)));
    color = mix(color,vec3(dot(color,vec3(0.3,0.6,0.1))),0.42*soot);
    color *= mix(vec3(1.0),vec3(0.57,0.57,0.63),soot);
    color = mix(color,mist,min(haze,1.0)*0.97);
    // The world dims into blue night under the same clock that moves the sun and moon.
    color *= mix(0.58,1.0,clamp(daylight,0.0,1.0));
    fragColor = vec4(color,1.0);
}
