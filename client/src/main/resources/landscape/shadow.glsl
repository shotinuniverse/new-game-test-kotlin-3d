uniform sampler2D sunDepth;
uniform mat4 sunMatrix;
uniform float shadowPower;
float sunShade(vec3 point) {
    if(shadowPower<=0.0) return 0.0;
    vec3 q=(sunMatrix*vec4(point,1.0)).xyz*0.5+0.5;
    float edge=max(abs(q.x-0.5),abs(q.y-0.5));
    if(edge>=0.499 || q.z<0.0 || q.z>1.0) return 0.0;
    float blocked=0.0;
    for(int i=-1;i<=1;i++) for(int j=-1;j<=1;j++)
        blocked+=step(texture2D(sunDepth,q.xy+vec2(float(i),float(j))/1024.0).r,q.z-0.0011);
    return shadowPower*(1.0-smoothstep(0.42,0.499,edge))*blocked/9.0;
}

