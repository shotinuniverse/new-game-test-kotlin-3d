#version 430 compatibility
in vec3 pos, norm, local;
in vec4 tint;
in vec2 uv;
out vec4 fragColor;
uniform vec3 camera, sun, emission;
uniform vec4 lamps[4], climate, maps;
uniform vec2 factors, detail;
uniform int hdrScene;
uniform int kind, textured, fogged, opaque, smoothNormals;
uniform sampler2D albedo, surface, bump, ao, glow;
const float PI=3.14159265;
vec3 linearRGB(vec3 x){
    return mix(x/12.92,pow((x+0.055)/1.055,vec3(2.4)),step(vec3(0.04045),x));
}
vec3 displayRGB(vec3 x){
    return mix(x*12.92,1.055*pow(x,vec3(1.0/2.4))-0.055,step(vec3(0.0031308),x));
}
vec3 fresnel(vec3 f,float c){return f+(1.0-f)*pow(clamp(1.0-c,0.0,1.0),5.0);}
vec3 light(vec3 n,vec3 v,vec3 l,vec3 base,vec3 f,float r,float m){
    float nl=max(dot(n,l),0.0), nv=max(dot(n,v),0.001);
    vec3 h=normalize(v+l);
    float nh=max(dot(n,h),0.0), a2=r*r*r*r;
    float d=nh*nh*(a2-1.0)+1.0;
    float k=(r+1.0)*(r+1.0)*0.125;
    vec3 F=fresnel(f,dot(v,h));
    float vis=0.25/((nl*(1.0-k)+k)*(nv*(1.0-k)+k));
    return nl*((1.0-F)*(1.0-m)*base+F*a2*vis/(d*d))/PI;
}
vec3 environment(vec3 dir){
    float up=smoothstep(-0.45,0.85,dir.y);
    vec3 sky=mix(vec3(0.42,0.61,0.90),vec3(0.58,0.61,0.65),climate.z);
    return mix(vec3(0.009,0.016,0.036)*(0.4+up),mix(vec3(0.22,0.16,0.11),sky,up),climate.x);
}
void main(){
    vec3 v=normalize(camera-pos);
    vec3 dx=dFdx(pos), dy=dFdy(pos);
    vec3 n=normalize(cross(dx,dy));
    if(smoothNormals==1 && dot(norm,norm)>0.00001) n=normalize(norm);
    if(dot(n,v)<0.0)n=-n;
    vec4 tex=textured==1 ? texture(albedo,uv) : vec4(1.0);
    vec3 base=kind==0 ? tint.rgb*linearRGB(tex.rgb) : linearRGB(tint.rgb);
    vec2 mr=factors;
    if(maps.x>0.5)mr*=texture(surface,uv).bg;
    if(maps.y>0.5){
        vec2 u=dFdx(uv), w=dFdy(uv);
        float det=u.x*w.y-u.y*w.x;
        vec3 t=(dx*w.y-dy*u.y)*sign(det);
        t-=n*dot(t,n);
        if(abs(det)>1e-12 && dot(t,t)>1e-20){
            t=normalize(t);
            vec3 b=cross(n,t)*sign(dot(cross(n,t),(dy*u.x-dx*w.x)*sign(det)));
            vec3 q=texture(bump,uv).xyz*2.0-1.0;
            n=normalize(mat3(t,b,n)*vec3(q.xy*detail.x,q.z));
        }
    }
    // Stone, timber, cloth, leather, coat and brass use distinct grain scales.
    vec3 p=kind<=2 ? pos : local;
    float grain=sin(83.0*p.x+51.0*p.y+39.0*p.z)*sin(37.0*p.x-61.0*p.z+31.0*p.y);
    if(kind==2)grain=sin(79.0*(p.x+p.z)+3.0*sin(5.0*p.y+grain*0.25));
    if(kind==3)grain=sin(190.0*p.z)*sin(180.0*(p.x+p.y));
    if(kind==5)grain=sin(160.0*(p.x+p.y)+8.0*p.z+grain);
    if(kind>0){
        grain*=1.0-smoothstep(0.003,0.035,length(dx)+length(dy));
        base*=1.0+grain*(kind==2 ? 0.16 : 0.07);
        mr.y+=grain*0.045;
    }
    vec2 wall=vec2(2.3,4.1)-abs(pos.xz-vec2(16.0,15.6));
    float room=smoothstep(-0.2,0.65,min(wall.x,wall.y))*(1.0-smoothstep(3.45,4.0,pos.y));
    float wet=climate.w*max(n.y,0.0)*(1.0-room)*(kind==0 ? 0.36 : 1.0);
    float r=clamp(mix(mr.y,0.19,wet),0.09,1.0), m=mr.x;
    base*=1.0-0.24*wet;
    vec3 f=mix(vec3(0.04),base,m);
    float occ=maps.z>0.5 ? mix(1.0,texture(ao,uv).r,detail.y) : 1.0;
    vec3 F=fresnel(f,max(dot(n,v),0.0));
    vec3 c=occ*((1.0-F)*(1.0-m)*base*environment(n)+F*environment(reflect(-v,n))*(1.0-0.72*r));
    c*=mix(1.0,0.42,room)*(0.75+0.25*smoothstep(0.0,0.32,pos.y));
    c+=light(n,v,normalize(sun),base,f,r,m)*vec3(3.9,3.55,3.1)*climate.y*(1.0-0.87*sunShade(pos))*(1.0-room);
    for(int i=0;i<4;i++){
        vec3 delta=lamps[i].xyz-pos;
        float d2=dot(delta,delta);
        c+=light(n,v,delta*inversesqrt(max(d2,0.0001)),base,f,r,m)*vec3(1.0,0.53,0.19)*lamps[i].w/(0.18+d2);
    }
    vec3 wick=vec3(14.25,2.66,15.6)-pos;
    c+=vec3(1.0,0.43,0.12)*(0.09+0.21*(1.0-climate.x))/(0.16+dot(wick,wick))*room;
    c+=emission*(maps.w>0.5 ? linearRGB(texture(glow,uv).rgb) : vec3(1.0));
    if(kind==5)c+=base*0.14*climate.x*pow(1.0-clamp(dot(n,v),0.0,1.0),3.0);
    vec3 rgb=displayRGB(hdrScene==1 ? max(c,vec3(0.0)) : c/(1.0+0.55*c));
    if(fogged==1)rgb=mix(rgb,gl_Fog.color.rgb,clamp((distance(camera,pos)-gl_Fog.start)*gl_Fog.scale,0.0,1.0));
    fragColor=vec4(rgb,opaque==1 ? 1.0 : tint.a*tex.a);
}
