
varying vec3 world;
varying vec4 tint;
varying float material;
varying vec2 leaf;

// Warm light from one gas lantern striking wet granite. Mirrors StreetLighting.posts.
vec3 lanternGlow(vec3 surface, vec3 n, vec3 eye, vec2 lamp, float wet) {
    vec3 toLamp = vec3(lamp.x, 2.66, lamp.y) - surface;
    float dist = length(toLamp);
    vec3 l = toLamp / max(dist, 0.001);
    float falloff = 1.0 / (1.0 + 0.50 * dist * dist);
    float diffuse = max(dot(n, l), 0.0) * falloff;
    vec3 h = normalize(l + eye);
    float gloss = mix(26.0, 210.0, wet);
    float spec = pow(max(dot(n, h), 0.0), gloss) * falloff;
    return vec3(1.0, 0.56, 0.25) * diffuse * 1.35 +
           vec3(1.0, 0.65, 0.36) * spec * (0.9 + 3.8 * wet);
}
void main() {
    vec2 p = world.xz;
    // Keep the third-person camera from drowning in foliage: leaf cards and twigs close
    // to the lens dissolve through a leafy dither mask instead of filling the screen.
    if ((material > 0.5 && material < 1.5) || material > 3.6) {
        float near = smoothstep(1.15, 3.05, distance(world.xz, camera.xz));
        float dither = field(world.xz * 11.0 + world.y * 3.7);
        if (near < dither * 0.95 + 0.03) discard;
    }
    vec3 delta = world-camera;
    float dist = length(delta);
    // Fade sub-pixel procedural micro-detail with camera distance. Without this, the
    // 94× grain and 10× grit alias into crawling "boiling" pixels while the camera walks.
    float microDetail = 1.0 - smoothstep(4.0, 20.0, dist);
    vec3 color = tint.rgb;
    vec3 lampLight = vec3(0.0);
    float sunlit = smoothstep(0.26,0.72,field(p*0.098-vec2(0.019,0.005)*time));
    if (material < 0.5) {
        float patches = field(p*1.05);
        float grit = mix(0.5, layers(p*10.0), mix(0.35, 1.0, microDetail));
        float grain = field(p*94.0);
        float detail = 1.0-smoothstep(3.5,19.0,dist);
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
            float sheen = pow(max(0.0,dot(normalize(delta.xz+vec2(0.0001)),normalize(sunDir.xz))),12.0);
            granite += rain*sheen*vec3(0.32,0.26,0.143)*(0.34+grit);
            // Rainwater gathers in the hollows: darker stone, broken mirror normals and
            // stretched amber highlights from every nearby lantern.
            float puddle = smoothstep(0.34,0.70,patches*0.63+grit*0.37);
            // Rain soaks every stone; fair weather leaves only scattered damp hollows.
            float wet = mix(puddle*0.45, 0.55+puddle*0.45, rainAmount);
            granite *= mix(1.0,0.72,wet);
            if (leaf.x < 1.25 && dist < 30.0) {
                vec3 eye = normalize(camera-world);
                float na = (field(p*vec2(15.0,11.0))-0.5)*microDetail;
                float nb = (field(p*vec2(11.0,17.0)+vec2(4.2,7.7))-0.5)*microDetail;
                vec3 n = normalize(vec3(na*0.25*(0.35+wet),1.0,nb*0.25*(0.35+wet)));
                vec3 g = vec3(0.0);
                g += lanternGlow(world,n,eye,vec2(-3.5,19.0),wet);
                g += lanternGlow(world,n,eye,vec2(3.4,22.4),wet);
                g += lanternGlow(world,n,eye,vec2(-3.5,26.4),wet);
                g += lanternGlow(world,n,eye,vec2(3.5,33.6),wet);
                g += lanternGlow(world,n,eye,vec2(-3.45,36.8),wet);
                g += lanternGlow(world,n,eye,vec2(-4.4,40.8),wet);
                g += lanternGlow(world,n,eye,vec2(4.4,40.8),wet);
                lampLight = g * (0.55 + 0.55*granite.r);
            }
            color = mix(color,granite*(0.72+0.51*grit),paving);
        }
        vec3 slope = normalize(cross(dFdx(world),dFdy(world)));
        color *= 0.89+0.26*max(0.0,dot(slope,normalize(sunDir)));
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
    // The old shader lit stone and foliage with the same dusk palette from noon to midnight.
    // Keep a cool, low ambient floor at night and let real daytime lift the whole landscape.
    float day = smoothstep(0.06,0.82,daylight);
    color *= mix(vec3(0.50,0.57,0.72),vec3(1.30,1.18,0.99),day);
    if (material < 0.5 || (material > 2.5 && material < 3.5)) {
        float shade = texture2D(lookup,p/160.0+0.5).g;
        float flecks = field(p*7.0+0.16*sin(time*1.8+p.y));
        color *= mix(vec3(1.0),vec3(0.36,0.51,0.62),shade*(0.65+0.4*flecks));
    }
    color *= mix(vec3(0.59,0.68,0.81),vec3(1.03,0.85,0.71),sunlit);
    float nightAmount = smoothstep(0.12,0.78,1.0-daylight);
    color += lampLight * nightAmount;
    float haze = smoothstep(3.0,52.0,dist);
    float lowFog = (1.0-smoothstep(0.0,3.6,world.y))*smoothstep(5.0,21.0,dist);
    haze += (1.0-haze)*lowFog*(0.18+0.38*field(p*0.13-time*0.009));
    vec3 mist = mix(vec3(0.055,0.075,0.12),vec3(0.39,0.50,0.58),day)
        +vec3(0.261,0.147,0.047)*pow(max(0.0,dot(normalize(delta),sunDir)),5.0)
        *sunVisibility()*(0.25+0.75*day);
    float soot = 1.0-smoothstep(13.0,29.0,length((camera.xz-vec2(0.0,37.0))*vec2(0.85,1.0)));
    color = mix(color,vec3(dot(color,vec3(0.3,0.6,0.1))),0.42*soot);
    color *= mix(vec3(1.0),vec3(0.57,0.57,0.63),soot);
    gl_FragColor = vec4(mix(color,mist,haze*0.97),1.0);
}
