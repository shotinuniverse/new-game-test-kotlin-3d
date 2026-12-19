varying vec3 world;
varying vec4 tint;
varying float material;
varying vec2 leaf;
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
        color = mix(color,vec3(0.55,0.405,0.255),soil*0.63*smoothstep(-0.24,0.0,world.y));
        color *= 0.96+0.26*(patches-0.5)+detail*((grit-0.5)*0.68+(grain-0.5)*0.19);
        vec3 slope = normalize(cross(dFdx(world),dFdy(world)));
        color *= 0.89+0.26*max(0.0,dot(slope,normalize(sun)));
    } else if(material < 1.5) {
        float edge = 0.62*(1.0-leaf.x*leaf.x)*(1.0-0.18*leaf.x);
        float ribs = abs(fract(leaf.x*4.7-abs(leaf.y)*2.2)-0.5);
        if(abs(leaf.y) > edge*(0.94+0.12*ribs)) discard;
        color *= 0.95+0.18*exp(-42.0*abs(leaf.y))+0.09*exp(-19.0*ribs);
    } else if(material < 2.5) {
        float bark = field(vec2((world.x+world.z)*47.0,world.y*3.7));
        color *= 0.65+0.66*bark;
    } else if(material > 4.5) {
        float branch = field(vec2(leaf.y*24.0,leaf.x*3.0+world.z));
        if(abs(leaf.x) > (1.0-leaf.y)*(0.38+0.65*branch)) discard;
        color *= 0.74+0.42*branch;
    }
    if (material < 0.5 || (material > 2.5 && material < 3.5)) {
        float shade = texture2D(lookup,p/80.0+0.5).g;
        float flecks = field(p*7.0+0.16*sin(time*1.8+p.y));
        color *= mix(vec3(1.0),vec3(0.36,0.51,0.62),shade*(0.65+0.4*flecks));
    }
    color *= mix(vec3(0.81,0.88,0.94),vec3(1.09,1.04,0.95),sunlit);
    float haze = smoothstep(5.0,55.0,dist);
    vec3 mist = vec3(0.73,0.84,0.88)+vec3(0.18,0.1,0.0)*max(0.0,dot(normalize(delta),sun));
    gl_FragColor = vec4(mix(color,mist,haze*0.93),1.0);
}
