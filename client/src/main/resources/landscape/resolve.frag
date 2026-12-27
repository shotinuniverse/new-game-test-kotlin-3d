#version 430 compatibility
uniform sampler2D scene;
uniform vec2 pixel;
uniform vec2 outputPixel;
uniform float exposure;
uniform int fxaa;
out vec4 fragColor;
const vec3 weights=vec3(0.2126,0.7152,0.0722);
float luma(vec3 c){return dot(c,weights);}
vec3 tap(vec2 uv){return max(texture(scene,uv).rgb,vec3(0.0));}

// Directional FXAA. Keep low-contrast fabric and stone texture intact.
vec3 filtered(vec2 uv){
    vec3 mid=tap(uv);
    if(fxaa==0) return mid;
    float m=luma(mid);
    float nw=luma(tap(uv+pixel*vec2(-1,1)));
    float ne=luma(tap(uv+pixel*vec2(1,1)));
    float sw=luma(tap(uv+pixel*vec2(-1,-1)));
    float se=luma(tap(uv+pixel*vec2(1,-1)));
    float low=min(m,min(min(nw,ne),min(sw,se)));
    float high=max(m,max(max(nw,ne),max(sw,se)));
    if(high-low<max(0.035,high*0.12)) return mid;
    vec2 d=vec2(sw+se-nw-ne,nw+sw-ne-se);
    float reduce=max((nw+ne+sw+se)*0.03125,0.008);
    d=clamp(d/(min(abs(d.x),abs(d.y))+reduce),-6.0,6.0)*pixel;
    vec3 a=0.5*(tap(uv-d/6.0)+tap(uv+d/6.0));
    vec3 b=0.5*a+0.25*(tap(uv-d*0.5)+tap(uv+d*0.5));
    float y=luma(b);
    return mix(mid,(y<low || y>high)?a:b,0.86);
}
void main(){
    vec3 x=filtered(gl_FragCoord.xy*outputPixel);
    vec3 c=mix(x/12.92,pow((x+0.055)/1.055,vec3(2.4)),step(vec3(0.04045),x))*exposure;
    float y=luma(c);
    c=mix(vec3(y),c,0.96);
    c*=mix(vec3(0.982,1.0,1.024),vec3(1.026,1.008,0.974),smoothstep(0.04,0.55,y));
    // Linear midtones with a continuous shoulder for bright sky, brass and lamps.
    vec3 excess=max(c-0.52,0.0);
    c=min(c,vec3(0.52))+0.48*excess/(0.48+excess);
    vec3 rgb=mix(12.92*c,1.055*pow(c,vec3(1.0/2.4))-0.055,step(vec3(0.0031308),c));
    // A gentle toe keeps dark wool readable without lifting absolute black.
    rgb+=0.044*(1.0-smoothstep(0.10,0.36,rgb))*smoothstep(0.0,0.09,rgb);
    fragColor=vec4(rgb,1.0);
}
